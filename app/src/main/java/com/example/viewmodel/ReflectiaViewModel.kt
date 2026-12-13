package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AiUiState
import com.example.core.UiState
import com.example.data.GeminiReflectionService
import com.example.data.ReflectiaRepository
import com.example.model.CommunityComment
import com.example.model.CommunityPost
import com.example.model.GrowthPlan
import com.example.model.SocraticMessage
import com.example.model.Thought
import com.example.model.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "ReflectiaVM"
private const val STOP_TIMEOUT_MILLIS = 5000L

class ReflectiaViewModel(
    private val repository: ReflectiaRepository,
    private val geminiService: GeminiReflectionService,
    private val currentUserId: String,
    initialDisplayName: String?
) : ViewModel() {

    val userProfile: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError(error, "Failed to load profile")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    val thoughtsState: StateFlow<UiState<List<Thought>>> = repository.observeThoughts(currentUserId)
        .map<List<Thought>, UiState<List<Thought>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError(error, "Failed to load thoughts")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    val growthPlanState: StateFlow<UiState<GrowthPlan?>> = repository.observeLatestGrowthPlan(currentUserId)
        .map<GrowthPlan?, UiState<GrowthPlan?>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError(error, "Failed to load growth plan")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    val communityPostsState: StateFlow<UiState<List<CommunityPost>>> = repository.observeCommunityPosts()
        .map<List<CommunityPost>, UiState<List<CommunityPost>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError(error, "Failed to load community reflections")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    private val _isSavingThought = MutableStateFlow(false)
    val isSavingThought: StateFlow<Boolean> = _isSavingThought.asStateFlow()

    private val _thoughtAnalysisState = MutableStateFlow<AiUiState<Unit>>(AiUiState.Idle)
    val thoughtAnalysisState: StateFlow<AiUiState<Unit>> = _thoughtAnalysisState.asStateFlow()

    private val _growthGenerationState = MutableStateFlow<AiUiState<Unit>>(AiUiState.Idle)
    val growthGenerationState: StateFlow<AiUiState<Unit>> = _growthGenerationState.asStateFlow()

    private val _socraticReplyState = MutableStateFlow<AiUiState<Unit>>(AiUiState.Idle)
    val socraticReplyState: StateFlow<AiUiState<Unit>> = _socraticReplyState.asStateFlow()

    private val _socraticConversations = MutableStateFlow<Map<String, List<SocraticMessage>>>(emptyMap())
    val socraticConversations: StateFlow<Map<String, List<SocraticMessage>>> = _socraticConversations.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(initialDisplayName)
                .onFailure { err ->
                    Log.w(TAG, "Profile sync note: ${err.localizedMessage}")
                }
        }
    }

    fun observeSingleThought(thoughtId: String): StateFlow<UiState<Thought?>> =
        repository.observeThought(currentUserId, thoughtId)
            .map<Thought?, UiState<Thought?>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load thought")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    fun observeCommunityPost(postId: String): StateFlow<UiState<CommunityPost?>> =
        repository.observeCommunityPost(postId)
            .map<CommunityPost?, UiState<CommunityPost?>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load post")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    fun observeCommunityComments(postId: String): StateFlow<UiState<List<CommunityComment>>> =
        repository.observeCommunityComments(postId)
            .map<List<CommunityComment>, UiState<List<CommunityComment>>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load comments")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    fun observeUserResonated(postId: String): StateFlow<Boolean> =
        repository.observeUserResonated(postId, currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Resonance check failed", error)
                emit(false)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    fun createThought(
        title: String,
        content: String,
        tag: String,
        mood: String?,
        analyzeWithGemini: Boolean,
        shareAnonymously: Boolean,
        onCreated: (String) -> Unit
    ) {
        if (_isSavingThought.value) return
        viewModelScope.launch {
            _isSavingThought.value = true
            _actionError.value = null
            try {
                val alias = (userProfile.value as? UiState.Success)?.data?.anonymousAlias
                    ?.takeIf { it.isNotBlank() } ?: "Quiet Observer"

                val analysis = if (analyzeWithGemini) {
                    _thoughtAnalysisState.value = AiUiState.Loading
                    try {
                        geminiService.analyzeThought(title, content, tag, mood.orEmpty())
                    } catch (e: TimeoutCancellationException) {
                        Log.e(TAG, "Thought analysis timed out", e)
                        _thoughtAnalysisState.value = AiUiState.Error("Gemini analysis timed out. Thought saved without analysis.")
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Thought analysis failed", e)
                        _thoughtAnalysisState.value = AiUiState.Error(e.localizedMessage ?: "Philosophical analysis failed.")
                        null
                    }
                } else {
                    null
                }

                val result = repository.createThought(
                    userId = currentUserId,
                    title = title,
                    content = content,
                    tag = tag,
                    mood = mood,
                    shareAnonymously = shareAnonymously,
                    anonymousAlias = alias,
                    analysis = analysis
                )
                result.onSuccess { newId ->
                    if (analysis != null) {
                        _thoughtAnalysisState.value = AiUiState.Success(Unit)
                    }
                    _actionMessage.value = if (shareAnonymously) {
                        "Thought saved & shared anonymously to Commons"
                    } else {
                        "Thought saved"
                    }
                    onCreated(newId)
                }.onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Could not save thought."
                }
            } finally {
                _isSavingThought.value = false
            }
        }
    }

    fun analyzeExistingThought(thought: Thought) {
        viewModelScope.launch {
            _thoughtAnalysisState.value = AiUiState.Loading
            _actionError.value = null
            try {
                val analysis = geminiService.analyzeThought(
                    title = thought.title,
                    contentText = thought.content,
                    tag = thought.tag,
                    mood = thought.mood
                )
                repository.saveThoughtAnalysis(currentUserId, thought.id, analysis)
                    .onSuccess {
                        _thoughtAnalysisState.value = AiUiState.Success(Unit)
                    }
                    .onFailure { err ->
                        _thoughtAnalysisState.value = AiUiState.Error(err.localizedMessage ?: "Failed to save analysis.")
                    }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Analysis timed out", e)
                _thoughtAnalysisState.value = AiUiState.Error("Analysis timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to analyze thought", e)
                _thoughtAnalysisState.value = AiUiState.Error(e.localizedMessage ?: "Failed to analyze thought.")
            }
        }
    }

    fun sendSocraticFollowUp(thought: Thought, userPrompt: String) {
        val trimmed = userPrompt.trim()
        if (trimmed.isEmpty()) return
        val existingHistory = _socraticConversations.value[thought.id].orEmpty()
        _socraticConversations.value = _socraticConversations.value + (
            thought.id to (existingHistory + SocraticMessage(isUser = true, text = trimmed))
        )

        viewModelScope.launch {
            _socraticReplyState.value = AiUiState.Loading
            try {
                var finalReply = ""
                geminiService.streamSocraticReply(thought, existingHistory, trimmed).collect { partial ->
                    finalReply = partial
                    _socraticReplyState.value = AiUiState.Streaming(partial)
                }
                if (finalReply.isNotBlank()) {
                    val updated = _socraticConversations.value[thought.id].orEmpty() +
                        SocraticMessage(isUser = false, text = finalReply)
                    _socraticConversations.value = _socraticConversations.value + (thought.id to updated)
                    _socraticReplyState.value = AiUiState.Success(Unit)
                } else {
                    _socraticReplyState.value = AiUiState.Error("Model returned an empty response.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Socratic follow-up timed out", e)
                _socraticReplyState.value = AiUiState.Error("Reflection timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Socratic follow-up failed", e)
                _socraticReplyState.value = AiUiState.Error(e.localizedMessage ?: "Reflection failed.")
            }
        }
    }

    fun generateGrowthPlan() {
        val currentThoughts = (thoughtsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _growthGenerationState.value = AiUiState.Loading
            _actionError.value = null
            try {
                val draft = geminiService.synthesizeGrowthPlan(currentThoughts)
                repository.saveGrowthPlan(currentUserId, draft)
                    .onSuccess {
                        _growthGenerationState.value = AiUiState.Success(Unit)
                        _actionMessage.value = "Personalized growth plan updated"
                    }
                    .onFailure { err ->
                        _growthGenerationState.value = AiUiState.Error(err.localizedMessage ?: "Failed to save growth plan.")
                    }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Growth plan generation timed out", e)
                _growthGenerationState.value = AiUiState.Error("Growth plan generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Growth plan generation failed", e)
                _growthGenerationState.value = AiUiState.Error(e.localizedMessage ?: "Failed to generate growth plan.")
            }
        }
    }

    fun togglePractice(plan: GrowthPlan, practiceTitle: String) {
        viewModelScope.launch {
            repository.togglePracticeCompletion(currentUserId, plan, practiceTitle)
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Could not update practice."
                }
        }
    }

    fun toggleMilestone(plan: GrowthPlan, milestoneId: String) {
        viewModelScope.launch {
            repository.toggleMilestoneCompletion(currentUserId, plan, milestoneId)
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Could not update milestone."
                }
        }
    }

    fun shareExistingThought(thought: Thought) {
        viewModelScope.launch {
            val alias = (userProfile.value as? UiState.Success)?.data?.anonymousAlias
                ?.takeIf { it.isNotBlank() } ?: "Quiet Observer"
            repository.shareThoughtAnonymously(currentUserId, thought, alias)
                .onSuccess {
                    _actionMessage.value = "Shared anonymously to Commons"
                }
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to share reflection."
                }
        }
    }

    fun deleteThought(thoughtId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteThought(currentUserId, thoughtId)
                .onSuccess {
                    _actionMessage.value = "Thought deleted"
                    onDeleted()
                }
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to delete thought."
                }
        }
    }

    fun toggleResonance(postId: String, currentlyResonated: Boolean) {
        viewModelScope.launch {
            repository.toggleResonance(postId, currentUserId, currentlyResonated)
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to update resonance."
                }
        }
    }

    fun addCommunityComment(postId: String, body: String, onSent: () -> Unit = {}) {
        viewModelScope.launch {
            val alias = (userProfile.value as? UiState.Success)?.data?.anonymousAlias
                ?.takeIf { it.isNotBlank() } ?: "Quiet Observer"
            repository.addCommunityComment(postId, alias, body)
                .onSuccess { onSent() }
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to post reflection."
                }
        }
    }

    fun deleteCommunityPost(postId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteCommunityPost(postId)
                .onSuccess {
                    _actionMessage.value = "Post removed from Commons"
                    onDeleted()
                }
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to remove post."
                }
        }
    }

    fun deleteCommunityComment(postId: String, commentId: String) {
        viewModelScope.launch {
            repository.deleteCommunityComment(postId, commentId)
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to delete comment."
                }
        }
    }

    fun updateAnonymousAlias(alias: String) {
        viewModelScope.launch {
            repository.updateAnonymousAlias(currentUserId, alias)
                .onSuccess { _actionMessage.value = "Anonymous alias updated" }
                .onFailure { err ->
                    _actionError.value = err.localizedMessage ?: "Failed to update alias."
                }
        }
    }

    fun resetAiStates() {
        _thoughtAnalysisState.value = AiUiState.Idle
        _growthGenerationState.value = AiUiState.Idle
        _socraticReplyState.value = AiUiState.Idle
    }

    fun clearFeedback() {
        _actionError.value = null
        _actionMessage.value = null
    }

    private fun unwrapFirestoreError(error: Throwable, fallback: String): UiState.Error {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(TAG, fallback, root)
        return UiState.Error(root.message ?: fallback)
    }
}
