package com.dayquest.contentservice.repository;

import com.dayquest.contentservice.model.Report;
import com.dayquest.contentservice.model.ReportStatus;
import com.dayquest.contentservice.model.ReportType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ReportRepository extends JpaRepository<Report, UUID> {

    Page<Report> findByStatus(ReportStatus status, Pageable pageable);

    Page<Report> findByType(ReportType type, Pageable pageable);

    Page<Report> findByStatusAndType(ReportStatus status, ReportType type, Pageable pageable);

    List<Report> findByEntityId(UUID entityId);

    List<Report> findByReporterUuidOrderByCreatedAtDesc(UUID reporterUuid);

    long countByStatus(ReportStatus status);

    /** An unresolved report by this user about this thing, for de-duplication. */
    java.util.Optional<Report> findFirstByReporterUuidAndTypeAndEntityIdAndStatusIn(
            UUID reporterUuid, ReportType type, UUID entityId, java.util.Collection<ReportStatus> statuses);

    /** How many different people currently report this thing (auto-hide threshold). */
    @org.springframework.data.jpa.repository.Query("SELECT COUNT(DISTINCT r.reporterUuid) FROM Report r "
            + "WHERE r.type = :type AND r.entityId = :entityId AND r.status IN :statuses")
    long countDistinctReporters(@org.springframework.data.repository.query.Param("type") ReportType type,
                                @org.springframework.data.repository.query.Param("entityId") UUID entityId,
                                @org.springframework.data.repository.query.Param("statuses") java.util.Collection<ReportStatus> statuses);
}

