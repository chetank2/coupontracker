package com.example.coupontracker.worker

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.work.Operation
import androidx.work.WorkInfo
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CouponVerificationSchedulerTest {

    @Test
    fun `running state wins over queued terminal states`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(
                WorkInfo.State.SUCCEEDED,
                WorkInfo.State.ENQUEUED,
                WorkInfo.State.RUNNING
            )
        )

        assertEquals(CouponVerificationQueueState.RUNNING, state)
    }

    @Test
    fun `queued state is exposed for enqueued work`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(WorkInfo.State.ENQUEUED)
        )

        assertEquals(CouponVerificationQueueState.QUEUED, state)
    }

    @Test
    fun `terminal failures remain visible when no live work exists`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(
            listOf(WorkInfo.State.FAILED)
        )

        assertEquals(CouponVerificationQueueState.FAILED, state)
    }

    @Test
    fun `empty work list is idle`() {
        val state = CouponVerificationScheduler.mapWorkStatesToQueueState(emptyList())

        assertEquals(CouponVerificationQueueState.IDLE, state)
    }

    @Test
    fun `await work manager operation blocks until cancellation completes`() = runTest {
        val operation = FakeOperation()
        var completed = false

        val job = launch {
            awaitWorkManagerOperation(operation)
            completed = true
        }

        yield()
        assertFalse(completed)

        operation.complete()
        job.join()

        assertTrue(completed)
    }

    private class FakeOperation : Operation {
        private val stateLiveData = MutableLiveData<Operation.State>()
        private val future = SettableFuture.create<Operation.State.SUCCESS>()

        override fun getState(): LiveData<Operation.State> = stateLiveData

        override fun getResult(): ListenableFuture<Operation.State.SUCCESS> = future

        fun complete() {
            future.set(Operation.SUCCESS)
        }
    }
}
