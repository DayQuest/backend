package com.dayquest.videoservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;


@lombok.Getter
@lombok.Setter
@lombok.NoArgsConstructor
@lombok.AllArgsConstructor
@lombok.Builder
public class VideoUploadRequest {

    @NotBlank(message = "Title is required")
    @Size(max = 100, message = "Title must be less than 100 characters")
    private String title;

    @Size(max = 2000, message = "Description must be less than 2000 characters")
    private String description;

    private UUID questUuid;

    private List<String> hashtags;

    /** Display title of the quest, shown under the video; never trusted for anything else. */
    @Size(max = 255, message = "Quest title must be less than 255 characters")
    private String questTitle;

    /** Set from the gateway's X-Username header, never from the client body. */
    private String uploaderUsername;

    /** Optional cut from the app's editor; applied by the CDN transcode worker. */
    private VideoEdit edit;

    /** Friend group to post into; the video then stays inside that group. */
    private UUID groupUuid;
















}

