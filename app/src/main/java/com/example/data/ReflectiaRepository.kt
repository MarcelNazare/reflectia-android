package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.CommunityComment
import com.example.model.CommunityPost
import com.example.model.GrowthPlan
import com.example.model.GrowthPlanDraft
import com.example.model.PhilosophicalAnalysis
import com.example.model.ReflectionTags
import com.example.model.Thought
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.math.abs

class ReflectiaRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeTag(raw: String): String {
        val cleaned = raw.trim().lowercase().removePrefix("#").trim()
        return cleaned.ifBlank { "mind" }.take(40)
    }

    suspend fun ensureUserProfile(displayName: String?): Result<UserProfile> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val snapshot = docRef.get().await()
            val safeName = (displayName?.trim().takeIf { !it.isNullOrBlank() } ?: "Thinker").take(80)
            if (snapshot.exists()) {
                val existing = snapshot.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (existing != null) {
                    if (existing.displayName != safeName) {
                        docRef.update(
                            mapOf(
                                "displayName" to safeName,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                        return Result.success(existing.copy(displayName = safeName))
                    }
                    return Result.success(existing)
                }
            }
            val aliasIndex = abs(uid.hashCode()) % ReflectionTags.aliases.size
            val defaultAlias = ReflectionTags.aliases[aliasIndex]
            val payload = mapOf(
                "userId" to uid,
                "displayName" to safeName,
                "anonymousAlias" to defaultAlias,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(
                UserProfile(
                    id = uid,
                    userId = uid,
                    displayName = safeName,
                    anonymousAlias = defaultAlias
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun updateAnonymousAlias(userId: String, alias: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val trimmed = alias.trim()
            require(trimmed.length in 2..40) { "Alias must be between 2 and 40 characters." }
            db.collection("users").document(uid).update(
                mapOf(
                    "anonymousAlias" to trimmed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeThoughts(userId: String): Flow<List<Thought>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/thoughts"
        emitAll(
            db.collection("users").document(uid).collection("thoughts")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Thought::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeThought(userId: String, thoughtId: String): Flow<Thought?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/thoughts/$thoughtId"
        emitAll(
            db.collection("users").document(uid).collection("thoughts").document(thoughtId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        Thought::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun createThought(
        userId: String,
        title: String,
        content: String,
        tag: String,
        mood: String?,
        shareAnonymously: Boolean,
        anonymousAlias: String,
        analysis: PhilosophicalAnalysis?
    ): Result<String> {
        var docPath = "users/$userId/thoughts"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val safeTitle = title.trim().take(200)
            val safeContent = content.trim().take(10000)
            val safeTag = sanitizeTag(tag)
            require(safeTitle.isNotEmpty()) { "Title cannot be empty." }
            require(safeContent.isNotEmpty()) { "Thought content cannot be empty." }

            val thoughtRef = db.collection("users").document(uid).collection("thoughts").document()
            docPath = thoughtRef.path

            var postId: String? = null
            if (shareAnonymously) {
                val postRef = db.collection("community_posts").document()
                postId = postRef.id
                val safeAlias = anonymousAlias.trim().ifBlank { "Quiet Observer" }.take(40)
                val postPayload = buildMap<String, Any> {
                    put("authorId", uid)
                    put("anonymousAlias", safeAlias)
                    put("title", safeTitle)
                    put("content", safeContent.take(5000))
                    put("tag", safeTag)
                    if (analysis != null && analysis.insight.isNotBlank()) {
                        put("analysisSnippet", analysis.insight.take(1000))
                    }
                    put("visibility", "public")
                    put("resonanceCount", 0L)
                    put("commentCount", 0L)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                postRef.set(postPayload).await()
            }

            val thoughtPayload = buildMap<String, Any> {
                put("userId", uid)
                put("title", safeTitle)
                put("content", safeContent)
                put("tag", safeTag)
                val cleanMood = mood?.trim()?.take(40)
                if (!cleanMood.isNullOrBlank()) {
                    put("mood", cleanMood)
                }
                put("sharedAnonymously", shareAnonymously)
                if (!postId.isNullOrBlank()) {
                    put("communityPostId", postId)
                }
                if (analysis != null) {
                    put("analysisTradition", analysis.tradition.take(120))
                    put("analysisInsight", analysis.insight.take(5000))
                    put("analysisQuestion", analysis.socraticQuestion.take(1000))
                    put("analysisPractice", analysis.mindfulPractice.take(1000))
                    put("analysisResources", analysis.resources.take(5).map { it.take(300) })
                }
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            thoughtRef.set(thoughtPayload).await()
            Result.success(thoughtRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveThoughtAnalysis(
        userId: String,
        thoughtId: String,
        analysis: PhilosophicalAnalysis
    ): Result<Unit> {
        val docPath = "users/$userId/thoughts/$thoughtId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(thoughtId.isNotBlank()) { "Thought ID required." }
            db.collection("users").document(uid).collection("thoughts").document(thoughtId)
                .update(
                    mapOf(
                        "analysisTradition" to analysis.tradition.take(120),
                        "analysisInsight" to analysis.insight.take(5000),
                        "analysisQuestion" to analysis.socraticQuestion.take(1000),
                        "analysisPractice" to analysis.mindfulPractice.take(1000),
                        "analysisResources" to analysis.resources.take(5).map { it.take(300) },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun shareThoughtAnonymously(
        userId: String,
        thought: Thought,
        anonymousAlias: String
    ): Result<String> {
        val docPath = "community_posts"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(thought.id.isNotBlank()) { "Thought ID required." }
            if (thought.sharedAnonymously && thought.communityPostId.isNotBlank()) {
                return Result.success(thought.communityPostId)
            }
            val safeAlias = anonymousAlias.trim().ifBlank { "Quiet Observer" }.take(40)
            val postRef = db.collection("community_posts").document()
            val postPayload = buildMap<String, Any> {
                put("authorId", uid)
                put("anonymousAlias", safeAlias)
                put("title", thought.title.take(200))
                put("content", thought.content.take(5000))
                put("tag", sanitizeTag(thought.tag))
                if (thought.analysisInsight.isNotBlank()) {
                    put("analysisSnippet", thought.analysisInsight.take(1000))
                }
                put("visibility", "public")
                put("resonanceCount", 0L)
                put("commentCount", 0L)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            postRef.set(postPayload).await()
            db.collection("users").document(uid).collection("thoughts").document(thought.id)
                .update(
                    mapOf(
                        "sharedAnonymously" to true,
                        "communityPostId" to postRef.id,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(postRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteThought(userId: String, thoughtId: String): Result<Unit> {
        val docPath = "users/$userId/thoughts/$thoughtId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            require(thoughtId.isNotBlank()) { "Thought ID required." }
            db.collection("users").document(uid).collection("thoughts").document(thoughtId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeLatestGrowthPlan(userId: String): Flow<GrowthPlan?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "users/$uid/growth_plans/current"
        emitAll(
            db.collection("users").document(uid).collection("growth_plans").document("current")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        GrowthPlan::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun saveGrowthPlan(userId: String, draft: GrowthPlanDraft): Result<Unit> {
        val docPath = "users/$userId/growth_plans/current"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docRef = db.collection("users").document(uid).collection("growth_plans").document("current")
            val existing = docRef.get().await()
            val safeTheme = draft.focusTheme.trim().ifBlank { "Cultivating Stillness" }.take(200)
            val safeTradition = draft.tradition.trim().ifBlank { "Stoicism & Mindfulness" }.take(120)
            val safeSynthesis = draft.synthesis.trim().ifBlank { "Continue noticing your thoughts with compassion." }.take(5000)
            val safeMilestones = draft.milestones.take(10).map { m ->
                mapOf(
                    "id" to m.id,
                    "phaseNumber" to m.phaseNumber,
                    "phaseTitle" to m.phaseTitle.take(100),
                    "milestoneTitle" to m.milestoneTitle.take(200),
                    "description" to m.description.take(1000),
                    "associatedPractice" to m.associatedPractice.take(300),
                    "completed" to m.completed
                )
            }
            val safePractices = draft.practices.take(10).map { it.trim().take(240) }.filter { it.isNotEmpty() }
            val safeResources = draft.resources.take(10).map { it.trim().take(300) }.filter { it.isNotEmpty() }

            val updatePayload = mapOf(
                "focusTheme" to safeTheme,
                "tradition" to safeTradition,
                "synthesis" to safeSynthesis,
                "milestones" to safeMilestones,
                "practiceTitles" to safePractices,
                "completedPractices" to emptyList<String>(),
                "resources" to safeResources,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (existing.exists()) {
                docRef.update(updatePayload).await()
            } else {
                docRef.set(
                    updatePayload + mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePracticeCompletion(
        userId: String,
        plan: GrowthPlan,
        practiceTitle: String
    ): Result<Unit> {
        val docPath = "users/$userId/growth_plans/current"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val currentCompleted = plan.completedPractices.toMutableList()
            if (currentCompleted.contains(practiceTitle)) {
                currentCompleted.remove(practiceTitle)
            } else {
                currentCompleted.add(practiceTitle)
            }
            db.collection("users").document(uid).collection("growth_plans").document("current")
                .update(
                    mapOf(
                        "completedPractices" to currentCompleted.take(10),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleMilestoneCompletion(
        userId: String,
        plan: GrowthPlan,
        milestoneId: String
    ): Result<Unit> {
        val docPath = "users/$userId/growth_plans/current"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val updatedMilestones = plan.milestones.map { m ->
                val newStatus = if (m.id == milestoneId) !m.completed else m.completed
                mapOf(
                    "id" to m.id,
                    "phaseNumber" to m.phaseNumber,
                    "phaseTitle" to m.phaseTitle.take(100),
                    "milestoneTitle" to m.milestoneTitle.take(200),
                    "description" to m.description.take(1000),
                    "associatedPractice" to m.associatedPractice.take(300),
                    "completed" to newStatus
                )
            }
            db.collection("users").document(uid).collection("growth_plans").document("current")
                .update(
                    mapOf(
                        "milestones" to updatedMilestones,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeCommunityPosts(): Flow<List<CommunityPost>> = flow {
        val uid = requireUserId()
        val path = "community_posts"
        emitAll(
            db.collection("community_posts")
                .whereEqualTo("visibility", "public")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CommunityPost::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeCommunityPost(postId: String): Flow<CommunityPost?> = flow {
        val uid = requireUserId()
        val path = "community_posts/$postId"
        emitAll(
            db.collection("community_posts").document(postId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        CommunityPost::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeCommunityComments(postId: String): Flow<List<CommunityComment>> = flow {
        val uid = requireUserId()
        val path = "community_posts/$postId/comments"
        emitAll(
            db.collection("community_posts").document(postId).collection("comments")
                .whereEqualTo("visibility", "public")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CommunityComment::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeUserResonated(postId: String, userId: String): Flow<Boolean> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch" }
        val path = "community_posts/$postId/resonances/$uid"
        emitAll(
            db.collection("community_posts").document(postId)
                .collection("resonances").document(uid)
                .snapshots()
                .map { it.exists() }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun toggleResonance(
        postId: String,
        userId: String,
        currentlyResonated: Boolean
    ): Result<Unit> {
        val path = "community_posts/$postId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val postRef = db.collection("community_posts").document(postId)
            val resonanceRef = postRef.collection("resonances").document(uid)
            val batch = db.batch()
            if (currentlyResonated) {
                batch.delete(resonanceRef)
                batch.update(
                    postRef,
                    mapOf(
                        "resonanceCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    resonanceRef,
                    mapOf(
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    postRef,
                    mapOf(
                        "resonanceCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addCommunityComment(
        postId: String,
        anonymousAlias: String,
        body: String
    ): Result<Unit> {
        val path = "community_posts/$postId/comments"
        return try {
            val uid = requireUserId()
            val safeBody = body.trim().take(1500)
            require(safeBody.isNotEmpty()) { "Comment cannot be empty." }
            val safeAlias = anonymousAlias.trim().ifBlank { "Quiet Observer" }.take(40)
            val postRef = db.collection("community_posts").document(postId)
            val commentRef = postRef.collection("comments").document()
            val batch = db.batch()
            batch.set(
                commentRef,
                mapOf(
                    "postId" to postId,
                    "authorId" to uid,
                    "anonymousAlias" to safeAlias,
                    "body" to safeBody,
                    "visibility" to "public",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                postRef,
                mapOf(
                    "commentCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCommunityPost(postId: String): Result<Unit> {
        val path = "community_posts/$postId"
        return try {
            requireUserId()
            db.collection("community_posts").document(postId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCommunityComment(postId: String, commentId: String): Result<Unit> {
        val path = "community_posts/$postId/comments/$commentId"
        return try {
            requireUserId()
            db.collection("community_posts").document(postId)
                .collection("comments").document(commentId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
