package com.vanraj.quickfiletv

data class FileItem(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long
)

enum class SortField { NAME, DATE, SIZE }
enum class ViewMode { LIST, MEDIUM_GRID, LARGE_GRID }
