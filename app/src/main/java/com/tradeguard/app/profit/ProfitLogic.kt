package com.tradeguard.app.profit

import kotlin.math.abs

/** Decides what to do with a new confirmed balance reading. Pure Kotlin, unit-tested. */
object ProfitLogic {

    sealed class Decision {
        /** First reading of the session: it becomes the start balance. */
        data class SetBaseline(val baseline: Double) : Decision()
        /** Balance jumped too much (account switch / demo refill): restart from here. */
        data class ResetOnJump(val from: Double, val to: Double) : Decision()
        data class TargetReached(val profit: Double) : Decision()
        object Nothing : Decision()
    }

    fun evaluate(
        baseline: Double,
        previous: Double,
        balance: Double,
        target: Double,
        alreadyAlerted: Boolean,
        jumpResetFraction: Double,
    ): Decision {
        if (baseline.isNaN()) return Decision.SetBaseline(balance)
        if (!previous.isNaN() && previous > 0 && abs(balance - previous) / previous > jumpResetFraction) {
            return Decision.ResetOnJump(previous, balance)
        }
        val profit = balance - baseline
        if (!alreadyAlerted && target > 0 && profit >= target - 0.0001) return Decision.TargetReached(profit)
        return Decision.Nothing
    }
}
