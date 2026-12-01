package com.dayquest.contentservice.service;

import com.dayquest.common.events.ContentModerationEvent;
import com.dayquest.common.messaging.RabbitMQConstants;
import com.dayquest.contentservice.dto.CreateReportRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import com.dayquest.contentservice.model.Report;
import com.dayquest.contentservice.model.ReportReason;
import com.dayquest.contentservice.model.ReportStatus;
import com.dayquest.contentservice.model.ReportType;
import com.dayquest.contentservice.repository.ReportRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ReportService {

    private static final Logger logger = LoggerFactory.getLogger(ReportService.class);
    private static final List<ReportStatus> UNRESOLVED = List.of(ReportStatus.OPEN, ReportStatus.UNDER_REVIEW);

    private final ReportRepository reportRepository;

    @Autowired(required = false)
    private ModerationAlertService alertService;

    @Autowired(required = false)
    private RabbitTemplate rabbitTemplate;

    /**
     * A video reported by this many different users is hidden until a moderator
     * decides (DAYQUEST_AUTO_HIDE_REPORTS, 0 = off).
     */
    @Value("${dayquest.moderation.auto-hide-reports:3}")
    private int autoHideThreshold = 3;

    public ReportService(ReportRepository reportRepository) {
        this.reportRepository = reportRepository;
    }

    @Transactional
    public Report createReport(CreateReportRequest request, UUID reporterUuid) {
        // One open report per person per thing: repeats don't stack up the
        // queue or the auto-hide count.
        validate(request);
        if (request.getType() != ReportType.BUG) {
            Optional<Report> existing = reportRepository.findFirstByReporterUuidAndTypeAndEntityIdAndStatusIn(
                    reporterUuid, request.getType(), request.getEntityId(), UNRESOLVED);
            if (existing.isPresent()) {
                return existing.get();
            }
        }

        Report saved = saveNewReport(request, reporterUuid);

        boolean autoHidden = maybeAutoHide(saved);
        if (alertService != null && saved.getType() != ReportType.BUG) {
            alertService.reportCreated(saved, autoHidden);
        }
        return saved;
    }

    private boolean maybeAutoHide(Report report) {
        if (autoHideThreshold <= 0 || report.getType() != ReportType.VIDEO || rabbitTemplate == null) {
            return false;
        }
        long reporters = reportRepository.countDistinctReporters(ReportType.VIDEO, report.getEntityId(), UNRESOLVED);
        // Fire exactly once, when the threshold is first reached.
        if (reporters != autoHideThreshold) {
            return false;
        }
        try {
            rabbitTemplate.convertAndSend(RabbitMQConstants.VIDEO_EXCHANGE, RabbitMQConstants.MODERATION_ROUTING_KEY,
                    ContentModerationEvent.hideVideo(report.getEntityId(),
                            "Auto-hidden: reported by " + reporters + " users"));
            logger.info("Video {} reached {} distinct reports, auto-hide requested", report.getEntityId(), reporters);
            return true;
        } catch (Exception e) {
            logger.error("Failed to request auto-hide for video {}", report.getEntityId(), e);
            return false;
        }
    }

    void setAutoHideThreshold(int autoHideThreshold) {
        this.autoHideThreshold = autoHideThreshold;
    }

    private static void validate(CreateReportRequest request) {
        if (request.getType() != ReportType.BUG) {
            if (request.getEntityId() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Entity ID is required for " + request.getType() + " reports");
            }
            if (request.getReason() == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Report reason is required for " + request.getType() + " reports");
            }
        }
    }

    private Report saveNewReport(CreateReportRequest request, UUID reporterUuid) {
        Report report = new Report();
        report.setDescription(request.getDescription());
        report.setEntityId(request.getEntityId());
        report.setType(request.getType());
        report.setReason(request.getReason() != null ? request.getReason() : ReportReason.OTHER);
        report.setReporterUuid(reporterUuid);
        report.setStatus(ReportStatus.OPEN);
        return reportRepository.save(report);
    }

    public Optional<Report> getReport(UUID reportId) {
        return reportRepository.findById(reportId);
    }

    public List<Report> getReportsByReporter(UUID reporterUuid) {
        return reportRepository.findByReporterUuidOrderByCreatedAtDesc(reporterUuid);
    }

    public Page<Report> getReports(ReportStatus status, ReportType type, Pageable pageable) {
        if (status != null && type != null) {
            return reportRepository.findByStatusAndType(status, type, pageable);
        } else if (status != null) {
            return reportRepository.findByStatus(status, pageable);
        } else if (type != null) {
            return reportRepository.findByType(type, pageable);
        }
        return reportRepository.findAll(pageable);
    }

    @Transactional
    public boolean resolveReport(UUID reportId, ReportStatus newStatus, String modMessage, UUID modUuid) {
        return resolveReport(reportId, newStatus, modMessage, modUuid, null);
    }

    @Transactional
    public boolean resolveReport(UUID reportId, ReportStatus newStatus, String modMessage,
                                 UUID modUuid, String actionTaken) {
        Optional<Report> reportOpt = reportRepository.findById(reportId);
        if (reportOpt.isEmpty()) {
            return false;
        }

        Report report = reportOpt.get();
        report.setStatus(newStatus);
        report.setModMessage(modMessage);
        report.setActionTaken(actionTaken != null && actionTaken.length() > 255
                ? actionTaken.substring(0, 255)
                : actionTaken);
        report.setResolvedByUuid(modUuid);
        report.setResolvedAt(LocalDateTime.now());
        reportRepository.save(report);
        return true;
    }

    public long getOpenReportCount() {
        return reportRepository.countByStatus(ReportStatus.OPEN);
    }
}

