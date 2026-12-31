package com.tetherlut.edit.drive

import kotlinx.serialization.Serializable

/** Trạng thái Drive của một mục; [key] là `p:<photoId>`, `c:<collageId>` hoặc `v:<videoId>`. */
@Serializable
data class DriveItem(
    val key: String,
    val driveId: String? = null,
    val uploadedSavedAtMs: Long = 0,
    val failure: String? = null,
    /** savedAtMs of the version that failed; set together with [failure]. */
    val failedSavedAtMs: Long = 0,
    val attempts: Int = 0,
    val nextAttemptAtMs: Long = 0,
)

@Serializable
data class DriveShare(
    val id: String,
    val folderId: String,
    val link: String,
    val createdAtMs: Long,
    val itemKeys: List<String>,
    val copied: Set<String> = emptySet(),
)

@Serializable
data class DriveSessionState(
    val sessionId: String,
    val folderId: String? = null,
    val createdAtMs: Long,
    val items: Map<String, DriveItem> = emptyMap(),
    val shares: List<DriveShare> = emptyList(),
    val deleted: Boolean = false,
)

@Serializable
data class DriveRoot(val rootFolderId: String? = null)

sealed interface DriveJob {
    val sessionId: String

    data class EnsureFolder(override val sessionId: String) : DriveJob

    data class Upload(
        override val sessionId: String,
        val key: String,
        val uri: String,
        val fileName: String,
        val savedAtMs: Long,
        val replaceId: String?,
    ) : DriveJob

    data class CopyToShare(
        override val sessionId: String,
        val shareId: String,
        val key: String,
        val driveId: String,
    ) : DriveJob
}
