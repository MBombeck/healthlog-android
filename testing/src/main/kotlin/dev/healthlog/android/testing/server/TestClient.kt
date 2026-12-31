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

/** What a world is about to answer. One that holds an answer back waits, for a latch or asleep, and does not count: that page is meant to be seen without it. */
fun answersUnderWay(): List<String> = answering.filterKeys { it.state == Thread.State.RUNNABLE || it.state == Thread.State.BLOCKED }.values.sorted()

/** The client of a test world. Takes an interceptor that answers. */
fun testClient(): OkHttpClient.Builder = OkHttpClient.Builder().dispatcher(Dispatcher(threads)).addInterceptor { chain ->
    answering[Thread.currentThread()] = "${chain.request().method} ${chain.request().url.encodedPath}"
    try {
        chain.proceed(chain.request())
    } finally {
        answering.remove(Thread.currentThread())
    }
}
