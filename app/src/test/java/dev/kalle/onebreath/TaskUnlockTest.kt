package dev.kalle.onebreath

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class TaskUnlockTest {
    private fun session() = TaskUnlockSession { ArithmeticQuestion(6, 7, ArithmeticOperation.MULTIPLY) }

    @Test fun requiresFiveConsecutiveAnswers() {
        val task = session()
        repeat(4) { assertTrue(task.submit(42)); assertFalse(task.complete) }
        assertTrue(task.submit(42))
        assertTrue(task.complete)
        assertEquals(5, task.consecutive)
    }
    @Test fun anyMistakeRestartsFullRun() {
        val task = session()
        repeat(4) { task.submit(42) }
        assertFalse(task.submit(41))
        assertEquals(0, task.consecutive)
        repeat(4) { task.submit(42); assertFalse(task.complete) }
        task.submit(42)
        assertTrue(task.complete)
    }
    @Test fun repeatedSubmissionsAfterCompletionAreIgnored() {
        val task = session()
        repeat(5) { task.submit(42) }
        assertFalse(task.submit(42)); assertFalse(task.submit(0))
        assertTrue(task.complete)
        assertEquals(5, task.consecutive)
    }
    @Test fun abandoningTaskDoesNotCarryProgressToNextVisit() {
        val abandoned = session()
        repeat(4) { abandoned.submit(42) }
        val fresh = session()
        assertEquals(0, fresh.consecutive)
        assertFalse(fresh.complete)
    }
    @Test fun generatesBothOperationsAndExactBoundedDivisionWithoutRepeats() {
        val random = Random(73)
        val operations = mutableSetOf<ArithmeticOperation>()
        var previous: ArithmeticQuestion? = null
        repeat(2000) {
            val question = arithmeticQuestion(random, previous)
            assertNotEquals(previous, question)
            operations += question.operation
            assertTrue(question.right in 2..12)
            when (question.operation) {
                ArithmeticOperation.MULTIPLY -> { assertTrue(question.left in 2..12); assertEquals(question.left * question.right, question.answer) }
                ArithmeticOperation.DIVIDE -> { assertEquals(0, question.left % question.right); assertTrue(question.answer in 2..12) }
            }
            previous = question
        }
        assertEquals(ArithmeticOperation.entries.toSet(), operations)
    }
    @Test fun eachAttemptAdvancesToANewQuestion() {
        var generated = 0
        val task = TaskUnlockSession { ArithmeticQuestion(2, ++generated, ArithmeticOperation.MULTIPLY) }
        task.submit(0)
        assertEquals(2, task.question.right)
        task.submit(4)
        assertEquals(3, task.question.right)
        assertEquals(1, task.consecutive)
    }
}
