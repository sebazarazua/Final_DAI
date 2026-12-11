package ar.edu.dai.robotmonitor.repository

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import ar.edu.dai.robotmonitor.local.RobotDatabase
import ar.edu.dai.robotmonitor.mock.MockSettings
import ar.edu.dai.robotmonitor.remote.ApiClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID

class RoomRobotRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val configDir = File(context.cacheDir, "mock-test-${UUID.randomUUID()}")
    private val config = File(configDir, "mock_config.json")
    private val databaseName = "robots-test-${UUID.randomUUID()}.db"
    private lateinit var database: RobotDatabase
    private lateinit var repository: RoomRobotRepository

    @Before
    fun setUp() {
        check(configDir.mkdirs())
        openDatabase()
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(databaseName)
        configDir.deleteRecursively()
    }

    @Test
    fun unsuccessfulFetchesPreserveSnapshotAcrossReopenUntilSuccessfulEmpty() = runBlocking {
        setConfig("NORMAL")
        assertTrue(repository.observeFleet().first().isEmpty())
        repository.refreshFleet()
        val initial = repository.observeFleet().first()
        assertEquals(listOf("R01", "R02", "R03"), initial.map { it.id })

        database.close()
        openDatabase()
        assertEquals(initial, repository.observeFleet().first())
        setConfig("HTTP_ERROR")
        assertEquals(503, expectFailure<HttpException> { repository.refreshFleet() }.code())
        assertEquals(initial, repository.observeFleet().first())

        setConfig("TIMEOUT")
        expectFailure<SocketTimeoutException> { repository.refreshFleet() }
        assertEquals(initial, repository.observeFleet().first())

        config.writeText("{ JSON inválido")
        assertTrue(expectFailure<IOException> { repository.refreshFleet() }.message.orEmpty().contains("mock_config.json inválido"))
        assertEquals(initial, repository.observeFleet().first())

        setConfig("EMPTY")
        repository.refreshFleet()
        assertTrue(repository.observeFleet().first().isEmpty())
        database.close()
        openDatabase()
        assertTrue(repository.observeFleet().first().isEmpty())
    }

    @Test
    fun failedInsertRollsBackDeletionAndEarlierInserts() = runBlocking {
        setConfig("NORMAL")
        repository.refreshFleet()
        val initial = repository.observeFleet().first()

        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_insert BEFORE INSERT ON robots
            WHEN NEW.id = 'NEW-02'
            BEGIN SELECT RAISE(ABORT, 'Falla de inserción inducida por la prueba'); END
            """.trimIndent()
        )
        setConfig(
            "CUSTOM",
            """
            [
              {"id":"NEW-01","name":"A","sector":"A","battery":19,"status":"IDLE","ageSeconds":2},
              {"id":"NEW-02","name":"B","sector":"B","battery":20,"status":"IDLE","ageSeconds":2}
            ]
            """.trimIndent()
        )
        expectFailure<SQLiteConstraintException> { repository.refreshFleet() }
        assertEquals(initial, repository.observeFleet().first())

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_insert")
        repository.refreshFleet()
        val replaced = repository.observeFleet().first()
        assertEquals(listOf("NEW-01", "NEW-02"), replaced.map { it.id })
        assertEquals(listOf(19, 20), replaced.map { it.battery })
    }

    private fun openDatabase() {
        database = Room.databaseBuilder(context, RobotDatabase::class.java, databaseName).build()
        val isolatedConfig = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = configDir
        }
        repository = RoomRobotRepository(database, ApiClient(MockSettings(isolatedConfig)))
    }

    private fun setConfig(mode: String, robots: String = "[]") {
        config.writeText(
            """{"fetchMode":"$mode","operationMode":"ACCEPTED","operatorSource":"MOCK","robots":$robots}"""
        )
    }

    private suspend inline fun <reified T : Exception> expectFailure(block: () -> Unit): T {
        try {
            block()
        } catch (error: Exception) {
            if (error is T) return error
            throw error
        }
        throw AssertionError("Se esperaba ${T::class.java.simpleName}")
    }
}
