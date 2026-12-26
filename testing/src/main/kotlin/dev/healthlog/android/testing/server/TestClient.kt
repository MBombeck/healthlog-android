package dev.healthlog.android.testing.server

import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/** One pool for the requests of every test: a client of its own keeps its threads for a minute, and thousands of them were the limit of the machine. */
private val threads = ThreadPoolExecutor(0, Int.MAX_VALUE, 1, TimeUnit.SECONDS, SynchronousQueue()) { run -> Thread(run, "test-client").apply { isDaemon = true } }

/** The client of a test world. Takes an interceptor that answers. */
fun testClient(): OkHttpClient.Builder = OkHttpClient.Builder().dispatcher(Dispatcher(threads))
