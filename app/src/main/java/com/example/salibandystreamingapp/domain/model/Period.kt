package com.example.salibandystreamingapp.domain.model

sealed class Period {
    object NotStarted : Period()
    data class InProgress(val number: Int) : Period()
    object Intermission : Period()
    object Finished : Period()
}
