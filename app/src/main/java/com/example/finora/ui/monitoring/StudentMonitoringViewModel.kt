package com.example.finora.ui.monitoring

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.finora.data.model.LinkRequest
import com.example.finora.data.model.LinkedAccount
import com.example.finora.data.repository.MonitoringRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import java.util.Locale

class StudentMonitoringViewModel(
    private val repository: MonitoringRepository = MonitoringRepository()
) : ViewModel() {

    private val auth = FirebaseAuth.getInstance()

    private val _pendingRequests = MutableLiveData<List<LinkRequest>>()
    val pendingRequests: LiveData<List<LinkRequest>> = _pendingRequests

    private val _linkedProviders = MutableLiveData<List<LinkedAccount>>()
    val linkedProviders: LiveData<List<LinkedAccount>> = _linkedProviders

    private val _toastMessage = MutableLiveData<String?>()
    val toastMessage: LiveData<String?> = _toastMessage

    private val _loading = MutableLiveData<Boolean>()
    val loading: LiveData<Boolean> = _loading

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    fun fetchPendingRequests() {
        val userId = auth.currentUser?.uid ?: return
        _loading.value = true
        viewModelScope.launch {
            repository.getPendingRequestsForStudent(userId).onSuccess {
                _pendingRequests.value = it
            }.onFailure {
                _error.value = "Failed to fetch pending requests: ${it.message}"
            }
            _loading.value = false
        }
    }

    fun fetchLinkedProviders() {
        val userId = auth.currentUser?.uid ?: return
        _loading.value = true
        viewModelScope.launch {
            repository.getLinkedProviders(userId).onSuccess {
                _linkedProviders.value = it
            }.onFailure {
                _error.value = "Failed to fetch linked providers: ${it.message}"
            }
            _loading.value = false
        }
    }

    fun handleRequest(
        requestId: String,
        status: String
    ) {
        if (_loading.value == true) return

        _loading.value = true

        viewModelScope.launch {
            try {
                val result = repository.updateRequestStatus(
                    requestId = requestId,
                    status = status
                )

                result.onSuccess {
                    _toastMessage.value =
                        "Request ${status.lowercase(Locale.ROOT)} successfully."

                    fetchPendingRequests()

                    if (status.equals("Approved", ignoreCase = true)) {
                        fetchLinkedProviders()
                    }
                }.onFailure { error ->
                    _error.value =
                        error.message ?: "Unable to process the request."
                }

            } catch (e: Exception) {
                _error.value =
                    e.message ?: "Unexpected error while processing the request."

            } finally {
                _loading.value = false
            }
        }
    }

    fun unlinkProvider(providerId: String) {
        val studentId = auth.currentUser?.uid ?: return
        viewModelScope.launch {
            repository.unlinkAccount(providerId = providerId, studentId = studentId).onSuccess {
                _toastMessage.value = "Provider unlinked"
                fetchLinkedProviders()
            }.onFailure {
                _error.value = "Failed to unlink provider: ${it.message}"
            }
        }
    }

    fun getStudentUid(): String? = auth.currentUser?.uid
}
