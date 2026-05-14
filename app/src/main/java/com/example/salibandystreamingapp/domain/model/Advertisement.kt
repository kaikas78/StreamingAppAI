package com.example.salibandystreamingapp.domain.model

data class Advertisement(
    val id: String,
    val name: String,
    /** content:// URI of the local file. */
    val sourceUri: String,
    /** "IMAGE" or "PDF_PAGE" */
    val mediaType: String,
    /** 0 for images; 0-based page number for PDF pages. */
    val pageIndex: Int = 0,
    val durationSeconds: Int = 30,
    val order: Int
)
