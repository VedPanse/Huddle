package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A bounded local pipe double proves per-peer cancellation without touching the native radios. */
class MacNearbyIsolatedCancellationTest {
    @Test
    fun `a timed out peer is cancelled while the helper keeps delivering to another peer`() =
        runBlocking {
            if (!System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) return@runBlocking
            val directory = Files.createTempDirectory("huddle-cancel-helper")
            val helper = directory.resolve("helper.py")
            val started = directory.resolve("slow-send")
            val cancelled = directory.resolve("cancelled")
            Files.writeString(
                helper,
                """
                #!/usr/bin/python3
                import json, pathlib, sys
                def emit(value):
                    print(json.dumps(value), flush=True)
                for line in sys.stdin:
                    command = json.loads(line)
                    if command['type'] == 'start':
                        emit({'type':'ready','mode':'ble','revision':'a2ba4a485152f4ea648e56ab09d4a1a27311487b','delivery_ack':True})
                    elif command['type'] == 'send':
                        if command['endpoint'] == 'slow':
                            pathlib.Path(__file__).with_name('slow-send').touch()
                        else:
                            emit({'type':'send-result','request_id':command['request_id']})
                    elif command['type'] == 'cancel-send':
                        pathlib.Path(__file__).with_name('cancelled').touch()
                        emit({'type':'send-result','request_id':command['request_id'],'message':'Cancelled exact peer payload.'})
                        emit({'type':'disconnected','endpoint':command['endpoint']})
                """.trimIndent() + "\n",
            )
            assertTrue(helper.toFile().setExecutable(true))
            val transport = MacNearbyTransport(Dispatchers.IO, helper, deliveryTimeoutMillis = 1_000)
            try {
                withTimeout(5_000) {
                    transport.start(byteArrayOf(1))
                    val slow = async { runCatching { transport.send("slow", byteArrayOf(2), UUID.randomUUID().toString()) } }
                    while (!Files.exists(started)) delay(10)
                    transport.send("fast", byteArrayOf(3), UUID.randomUUID().toString())
                    assertIs<IOException>(slow.await().exceptionOrNull())
                    while (!Files.exists(cancelled)) delay(10)
                    transport.send("fast", byteArrayOf(4), UUID.randomUUID().toString())
                    assertTrue(transport.canRestartDiscovery)
                }
            } finally {
                transport.close()
                directory.toFile().deleteRecursively()
            }
        }
}
