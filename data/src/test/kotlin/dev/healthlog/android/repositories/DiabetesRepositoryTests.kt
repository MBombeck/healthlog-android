package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** `DiabetesRepositoryTests.swift` */
class DiabetesRepositoryTests : RecordRepositoryTest() {
    private val repository by lazy { DiabetesRepository(World(server).api) }

    @Test
    fun `reading asks for the flag`() = runBlocking<Unit> {
        server.answer = { Answer(200, """{"data":{"hasDiabetes":true}}""") }
        assertEquals(true, repository.fetch().hasDiabetes)
        assertEquals(listOf("GET /api/auth/me/diabetes"), server.asked)
    }

    @Test
    fun `writing sends the flag and takes what the server made of it`() = runBlocking<Unit> {
        server.answer = { Answer(200, """{"data":{"hasDiabetes":true}}""") }
        assertEquals(true, repository.update(hasDiabetes = true).hasDiabetes)
        assertEquals(listOf("PATCH /api/auth/me/diabetes"), server.asked)
        assertEquals("true", body().text("hasDiabetes"))
    }

    @Test
    fun `the flag can be taken back`() = runBlocking<Unit> {
        server.answer = { Answer(200, """{"data":{"hasDiabetes":false}}""") }
        assertEquals(false, repository.update(hasDiabetes = false).hasDiabetes)
        assertEquals("false", body().text("hasDiabetes"))
    }
}
