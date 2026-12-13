package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val anonymousAlias: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Thought(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val tag: String = "mind",
    val mood: String = "",
    val sharedAnonymously: Boolean = false,
    val communityPostId: String = "",
    val analysisTradition: String = "",
    val analysisInsight: String = "",
    val analysisQuestion: String = "",
    val analysisPractice: String = "",
    val analysisResources: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val hasAnalysis: Boolean
        get() = analysisInsight.isNotBlank()
}

@Keep
@IgnoreExtraProperties
data class GrowthMilestone(
    val id: String = "",
    val phaseNumber: Int = 1,
    val phaseTitle: String = "",
    val milestoneTitle: String = "",
    val description: String = "",
    val associatedPractice: String = "",
    val completed: Boolean = false
) {
    val isCompleted: Boolean
        get() = completed
}

@Keep
@IgnoreExtraProperties
data class GrowthPlan(
    @DocumentId val id: String = "",
    val userId: String = "",
    val focusTheme: String = "",
    val tradition: String = "",
    val synthesis: String = "",
    val milestones: List<GrowthMilestone> = emptyList(),
    val practiceTitles: List<String> = emptyList(),
    val completedPractices: List<String> = emptyList(),
    val resources: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CommunityPost(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val anonymousAlias: String = "",
    val title: String = "",
    val content: String = "",
    val tag: String = "mind",
    val analysisSnippet: String = "",
    val visibility: String = "public",
    val resonanceCount: Long = 0L,
    val commentCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CommunityComment(
    @DocumentId val id: String = "",
    val postId: String = "",
    val authorId: String = "",
    val anonymousAlias: String = "",
    val body: String = "",
    val visibility: String = "public",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class PhilosophicalAnalysis(
    val tradition: String,
    val insight: String,
    val socraticQuestion: String,
    val mindfulPractice: String,
    val resources: List<String>
)

data class GrowthPlanDraft(
    val focusTheme: String,
    val tradition: String,
    val synthesis: String,
    val milestones: List<GrowthMilestone>,
    val practices: List<String>,
    val resources: List<String>
)

data class SocraticMessage(
    val isUser: Boolean,
    val text: String
)

object ReflectionTags {
    val defaults = listOf("mind", "work", "home", "purpose", "heart")
    val moods = listOf("curious", "calm", "restless", "grateful", "uncertain", "inspired")
    val aliases = listOf(
        "Quiet Observer",
        "Stoic Wanderer",
        "Athenian Pilgrim",
        "Lucid Thinker",
        "Calm Seeker",
        "Phenomenal Mind",
        "Reflective Owl",
        "Gentle Questioner"
    )
}
