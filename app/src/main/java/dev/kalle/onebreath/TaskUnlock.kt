package dev.kalle.onebreath

import kotlin.random.Random

/** Transient challenge state only: answers and attempts are never persisted. */
enum class ArithmeticOperation(val symbol: String) { MULTIPLY("×"), DIVIDE("÷") }

data class ArithmeticQuestion(val left: Int, val right: Int, val operation: ArithmeticOperation) {
    val answer: Int get() = when (operation) {
        ArithmeticOperation.MULTIPLY -> left * right
        ArithmeticOperation.DIVIDE -> left / right
    }
    val prompt: String get() = "$left ${operation.symbol} $right"
}

fun arithmeticQuestion(random: Random = Random.Default, previous: ArithmeticQuestion? = null): ArithmeticQuestion {
    // Division is always exact and nonzero. Both operations practice the 2–12 times tables.
    while (true) {
        val a = random.nextInt(2, 13)
        val b = random.nextInt(2, 13)
        val next = if (random.nextBoolean()) ArithmeticQuestion(a, b, ArithmeticOperation.MULTIPLY)
            else ArithmeticQuestion(a * b, b, ArithmeticOperation.DIVIDE)
        if (next != previous) return next
    }
}

class TaskUnlockSession(private val nextQuestion: (ArithmeticQuestion?) -> ArithmeticQuestion = { arithmeticQuestion(previous = it) }) {
    var question = nextQuestion(null)
        private set
    var consecutive = 0
        private set
    val complete: Boolean get() = consecutive == REQUIRED

    /** Once complete, repeated submissions cannot grant a second approval. */
    fun submit(answer: Int): Boolean {
        if (complete) return false
        val correct = answer == question.answer
        consecutive = if (correct) consecutive + 1 else 0
        if (!complete) question = nextQuestion(question)
        return correct
    }

    companion object { const val REQUIRED = 5 }
}
