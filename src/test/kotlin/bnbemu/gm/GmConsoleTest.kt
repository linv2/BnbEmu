package bnbemu.gm

import bnbemu.domain.PlayerProfile
import bnbemu.domain.UserItemEntry
import bnbemu.repository.InMemoryPlayerRepository
import bnbemu.repository.SqlitePlayerRepository
import bnbemu.service.PlayerService
import bnbemu.utils.GmConfig
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files

class GmConsoleTest {

    private lateinit var repo: InMemoryPlayerRepository

    @BeforeEach
    fun setUp() {
        repo = InMemoryPlayerRepository()
        PlayerService.repository = repo
        repo.save(
            PlayerProfile(
                userId = 20001, username = "gmtest", charName = "测试员",
                level = 5, lucci = 100,
                inventory = listOf(
                    UserItemEntry(itemId = 2008, count = 2),
                    UserItemEntry(itemId = 2082, count = 1, equipSlot = 148),
                ),
            )
        )
    }

    @AfterEach
    fun tearDown() {
        GmHttpServer.stop()
    }

    @Test
    fun goldAndItemPersist() {
        val dbFile = Files.createTempFile("gm-test", ".db").toFile()
        dbFile.delete()
        val sqlite = SqlitePlayerRepository(dbFile.absolutePath)
        try {
            PlayerService.repository = sqlite
            sqlite.save(PlayerProfile(userId = 20002, username = "persist", charName = "落库", lucci = 1))
            GmService.setGold("persist", 88888)
            GmService.giveItem("persist", 2008, 3, "add")
            GmService.setLevel("persist", 12, 30)
        } finally {
            sqlite.close()
        }
        val reopened = SqlitePlayerRepository(dbFile.absolutePath)
        try {
            val p = reopened.findByUsername("persist")!!
            assertEquals(88888, p.lucci)
            assertEquals(12, p.level)
            assertEquals(30, p.exp)
            assertEquals(3, p.inventory.first { it.itemId == 2008 }.count)
        } finally {
            reopened.close()
            dbFile.delete()
        }
    }

    @Test
    fun deleteAndClearBagKeepsEquipped() {
        GmService.deleteItem("gmtest", 2008)
        assertFalse(repo.findByUsername("gmtest")!!.hasItem(2008))
        GmService.giveItem("gmtest", 2008, 1, "add")
        GmService.clearBag("gmtest", keepExpansion = true)
        val p = repo.findByUsername("gmtest")!!
        assertFalse(p.hasItem(2008))
        assertTrue(p.hasEquippedItem(2082), "清背包应保留已穿戴装备")
    }

    @Test
    fun apiAuthAndGold() {
        assertTrue(GmHttpServer.start(GmConfig(enabled = true, host = "127.0.0.1", port = 0, token = "s3cret")))
        val port = GmHttpServer.actualPort
        assertTrue(port > 0)
        val client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()

        fun req(path: String, token: String?, body: String? = null): HttpResponse<String> {
            val b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
            if (token != null) b.header("X-GM-Token", token)
            if (body != null) {
                b.header("Content-Type", "application/json")
                b.POST(HttpRequest.BodyPublishers.ofString(body))
            }
            return client.send(b.build(), HttpResponse.BodyHandlers.ofString())
        }

        assertEquals(401, req("/api/status", null).statusCode(), "无 token 应拒绝")
        assertEquals(401, req("/api/status", "wrong").statusCode(), "错 token 应拒绝")
        assertEquals(200, req("/api/status", "s3cret").statusCode())
        val gold = req("/api/account/gold", "s3cret", """{"accountKey":"gmtest","gold":424242}""")
        assertEquals(200, gold.statusCode(), gold.body())
        assertEquals(424242, repo.findByUsername("gmtest")!!.lucci)
        assertEquals(404, req("/api/nope", "s3cret").statusCode())
    }

    @Test
    fun publicBindWithoutTokenRefused() {
        assertFalse(GmHttpServer.start(GmConfig(enabled = false)))
        assertFalse(GmHttpServer.start(GmConfig(enabled = true, host = "0.0.0.0", port = 0, token = "")))
        assertFalse(GmHttpServer.running)
    }
}
