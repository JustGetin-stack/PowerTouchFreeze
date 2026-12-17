package com.example.powertouchfreeze

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide state holder shared between MainActivity, TouchFreezeService, and UnlockActivity.
 */
object FreezeStateManager {

    enum class Status {
        DISARMED,
        ARMED,
        FROZEN,
        UNLOCKING
    }

    private val _status = MutableStateFlow(Status.DISARMED)
    val status: StateFlow<Status> = _status.asStateFlow()

    @Volatile
    var lastPowerEventTimeMs: Long = 0L

    fun setDisarmed() {
        _status.value = Status.DISARMED
    }

    fun setArmed() {
        _status.value = Status.ARMED
    }

    fun setFrozen() {
        _status.value = Status.FROZEN
    }

    fun setUnlocking() {
        _status.value = Status.UNLOCKING
    }

    val isArmed: Boolean
        get() = _status.value != Status.DISARMED

    val isFrozen: Boolean
        get() = _status.value == Status.FROZEN || _status.value == Status.UNLOCKING
}
