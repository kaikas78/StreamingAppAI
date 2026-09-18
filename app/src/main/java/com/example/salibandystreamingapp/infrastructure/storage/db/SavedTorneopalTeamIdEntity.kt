package com.example.salibandystreamingapp.infrastructure.storage.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room row for [com.example.salibandystreamingapp.domain.model.SavedTorneopalTeamId].
 * [apiKeyId] references [SavedTorneopalApiKeyEntity.id] — no Room `@ForeignKey`
 * constraint is declared (the rest of this app's schema doesn't use them either,
 * and the whole DB uses `.fallbackToDestructiveMigration()`), so cleanup of
 * orphaned rows when a key is deleted is done explicitly in the view model via
 * [SavedTorneopalTeamIdDao.deleteByApiKeyId].
 */
@Entity(tableName = "saved_torneopal_team_ids")
data class SavedTorneopalTeamIdEntity(
    @PrimaryKey val id: String,
    val apiKeyId: String,
    val name: String,
    val teamId: String
)
