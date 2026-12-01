package com.dayquest.contentservice.service;

import com.dayquest.contentservice.dto.CreateReportRequest;
import com.dayquest.contentservice.model.Report;
import com.dayquest.contentservice.model.ReportReason;
import com.dayquest.contentservice.model.ReportStatus;
import com.dayquest.contentservice.model.ReportType;
import com.dayquest.contentservice.repository.ReportRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReportService Unit Tests")
class ReportServiceTest {

    @Mock
    private ReportRepository reportRepository;

    @InjectMocks
    private ReportService reportService;

    @Test
    @DisplayName("Should allow BUG report without entityId and default null reason to OTHER")
    void shouldCreateBugReportWithoutEntityId() {
        UUID reporter = UUID.randomUUID();
        CreateReportRequest request = CreateReportRequest.builder()
                .type(ReportType.BUG)
                .description("Upload button freezes on Safari")
                .build();

        when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

        Report saved = reportService.createReport(request, reporter);

        assertEquals(ReportType.BUG, saved.getType());
        assertEquals(ReportReason.OTHER, saved.getReason());
        assertNull(saved.getEntityId());
        assertEquals(ReportStatus.OPEN, saved.getStatus());
    }

    @Test
    @DisplayName("Should reject non-BUG report missing entityId or reason")
    void shouldRejectNonBugReportMissingEntityOrReason() {
        UUID reporter = UUID.randomUUID();

        CreateReportRequest missingEntity = CreateReportRequest.builder()
                .type(ReportType.VIDEO)
                .reason(ReportReason.SPAM)
                .build();
        assertThrows(ResponseStatusException.class, () -> reportService.createReport(missingEntity, reporter));

        CreateReportRequest missingReason = CreateReportRequest.builder()
                .type(ReportType.USER)
                .entityId(UUID.randomUUID())
                .build();
        assertThrows(ResponseStatusException.class, () -> reportService.createReport(missingReason, reporter));

        verifyNoInteractions(reportRepository);
    }

    private static CreateReportRequest videoReport(UUID videoId) {
        return CreateReportRequest.builder()
                .type(ReportType.VIDEO).entityId(videoId).reason(ReportReason.SPAM).build();
    }

    @Test
    @DisplayName("A repeat report by the same user returns the open one instead of adding another")
    void deduplicatesOpenReports() {
        UUID reporter = UUID.randomUUID();
        UUID videoId = UUID.randomUUID();
        Report open = new Report();
        when(reportRepository.findFirstByReporterUuidAndTypeAndEntityIdAndStatusIn(
                eq(reporter), eq(ReportType.VIDEO), eq(videoId), any())).thenReturn(java.util.Optional.of(open));

        assertSame(open, reportService.createReport(videoReport(videoId), reporter));
        verify(reportRepository, never()).save(any());
    }

    @Test
    @DisplayName("The report that reaches the distinct-reporter threshold auto-hides the video and says so in the alert")
    void autoHidesAtThreshold() {
        org.springframework.amqp.rabbit.core.RabbitTemplate rabbit =
                mock(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        ModerationAlertService alerts = mock(ModerationAlertService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(reportService, "rabbitTemplate", rabbit);
        org.springframework.test.util.ReflectionTestUtils.setField(reportService, "alertService", alerts);
        reportService.setAutoHideThreshold(3);
        UUID videoId = UUID.randomUUID();
        when(reportRepository.findFirstByReporterUuidAndTypeAndEntityIdAndStatusIn(any(), any(), any(), any()))
                .thenReturn(java.util.Optional.empty());
        when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reportRepository.countDistinctReporters(eq(ReportType.VIDEO), eq(videoId), any()))
                .thenReturn(2L, 3L, 4L);

        reportService.createReport(videoReport(videoId), UUID.randomUUID()); // 2: below
        reportService.createReport(videoReport(videoId), UUID.randomUUID()); // 3: hide
        reportService.createReport(videoReport(videoId), UUID.randomUUID()); // 4: already hidden

        ArgumentCaptor<com.dayquest.common.events.ContentModerationEvent> event =
                ArgumentCaptor.forClass(com.dayquest.common.events.ContentModerationEvent.class);
        verify(rabbit, times(1)).convertAndSend(eq("video.exchange"), eq("moderation.content"), event.capture());
        assertEquals(videoId, event.getValue().getVideoId());
        assertEquals(com.dayquest.common.events.ContentModerationEvent.Action.HIDE_VIDEO, event.getValue().getAction());
        verify(alerts, times(1)).reportCreated(any(), eq(true));
        verify(alerts, times(2)).reportCreated(any(), eq(false));
    }

    @Test
    @DisplayName("Alert text names type, reason and target but never the reporter")
    void alertTextHasNoReporterIdentity() {
        Report report = new Report();
        UUID reporter = UUID.randomUUID();
        report.setType(ReportType.VIDEO);
        report.setReason(ReportReason.SPAM);
        report.setEntityId(UUID.randomUUID());
        report.setReporterUuid(reporter);
        report.setDescription("my private note");

        String text = ModerationAlertService.describe(report, false);

        assertTrue(text.contains("VIDEO") && text.contains("SPAM"));
        assertFalse(text.contains(reporter.toString()));
        assertFalse(text.contains("my private note"));
        assertFalse(new ModerationAlertService("").isEnabled());
    }

    @Test
    @DisplayName("Resolving a report stores the moderation action and audit")
    void shouldStoreActionTaken() {
        UUID reportId = UUID.randomUUID();
        UUID moderator = UUID.randomUUID();
        Report report = Report.builder()
                .id(reportId)
                .type(ReportType.VIDEO)
                .status(ReportStatus.OPEN)
                .build();

        when(reportRepository.findById(reportId)).thenReturn(java.util.Optional.of(report));
        when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

        boolean resolved = reportService.resolveReport(
                reportId, ReportStatus.RESOLVED, "Hidden for harassment", moderator, "VIDEO_HIDDEN");

        assertTrue(resolved);
        assertEquals(ReportStatus.RESOLVED, report.getStatus());
        assertEquals("Hidden for harassment", report.getModMessage());
        assertEquals("VIDEO_HIDDEN", report.getActionTaken());
        assertEquals(moderator, report.getResolvedByUuid());
        assertNotNull(report.getResolvedAt());
        verify(reportRepository).save(report);
    }
}
