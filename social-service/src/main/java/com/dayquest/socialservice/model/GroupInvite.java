package com.dayquest.socialservice.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "group_invites",
    uniqueConstraints = @UniqueConstraint(name = "uk_group_invites_group_invitee",
        columnNames = {"groupId", "inviteeUuid"}))
@Getter
@Setter
public class GroupInvite {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID groupId;

    @Column(nullable = false)
    private UUID inviterUuid;

    @Column(nullable = false)
    private UUID inviteeUuid;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private GroupInviteStatus status;

    @CreationTimestamp
    @Column(nullable = false)
    private LocalDateTime createdAt;
}
