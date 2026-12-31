package dev.healthlog.android.testing.server

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/** One pool for the requests of every test: a client of its own keeps its threads for a minute, and thousands of them were the limit of the machine. */
private val threads = ThreadPoolExecutor(0, Int.MAX_VALUE, 1, TimeUnit.SECONDS, SynchronousQueue()) { run -> Thread(run, "test-client").apply { isDaemon = true } }

private val answering = ConcurrentHashMap<Thread, String>()

/**
 * What a world is about to answer, and what the app still does with an answer that has come: it reads and stores it on
 * threads of its own. One that holds an answer back waits, for a latch or asleep, and does not count: that page is
 * meant to be seen without it.
 */
fun answersUnderWay(): List<String> {
    // Not toMap(): it asks for the size first, and the last answer may be gone by then.
    val answers = HashMap(answering)
    val threads = arrayOfNulls<Thread>(Thread.activeCount() + 64).also(Thread::enumerate).filterNotNull()
    val readers = threads.filter { thread -> thread !in answers && workers.any(thread.name::startsWith) && thread.isBusy }.map { "work on ${it.name}" }
    return (answers.filterKeys { it.isBusy }.values + readers).sorted()
}

private val workers = listOf("test-client", "DefaultDispatcher-worker", "arch_disk_io")

private val Thread.isBusy: Boolean
    get() = state == Thread.State.RUNNABLE || state == Thread.State.BLOCKED

/** The client of a test world. Takes an interceptor that answers. */
fun testClient(): OkHttpClient.Builder = OkHttpClient.Builder().dispatcher(Dispatcher(threads)).addInterceptor { chain ->
    answering[Thread.currentThread()] = "${chain.request().method} ${chain.request().url.encodedPath}"
    try {
        chain.proceed(chain.request())
    } finally {
        answering.remove(Thread.currentThread())
    }
}
