package com.kotlinfoundation.koko.data.source.nearby

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The owned helper is a radio-free process double; real pipe ordering and correlated receipts remain exercised. */
class MacNearbyConcurrentDeliveryTest {
    @Test
    fun `a slow peer receipt cannot block another peer or a control command`() =
        runBlocking {
            if (!System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) return@runBlocking
            val directory = Files.createTempDirectory("huddle-concurrent-helper")
            val marker = directory.resolve("first-send")
            val helper = directory.resolve("helper.py")
            Files.writeString(
                helper,
                """
                #!/usr/bin/python3
                import json, pathlib, sys
                first = None
                def emit(value):
                    print(json.dumps(value), flush=True)
                for line in sys.stdin:
                    command = json.loads(line)
                    if command['type'] == 'start':
                        emit({'type':'ready', 'mode':'ble', 'revision':'a2ba4a485152f4ea648e56ab09d4a1a27311487b', 'delivery_ack':True})
                    elif command['type'] == 'send':
                        if first is None:
                            first = command['request_id']
                            pathlib.Path(__file__).with_name('first-send').touch()
                        elif command['endpoint'] == 'failed-peer':
                            emit({'type':'send-result', 'request_id':command['request_id'], 'message':'This peer disconnected.'})
                        else:
                            emit({'type':'send-result', 'request_id':command['request_id']})
                    elif command['type'] == 'approve':
                        emit({'type':'send-result', 'request_id':first})
                """.trimIndent() + "\n",
            )
            assertTrue(helper.toFile().setExecutable(true))
            val transport = MacNearbyTransport(Dispatchers.IO, helper)
            try {
                withTimeout(5_000) {
                    transport.start(byteArrayOf(1))
                    val slow = async { transport.send("slow-peer", byteArrayOf(2)) }
                    while (!Files.exists(marker)) delay(10)
                    assertFailsWith<IOException> { transport.send("failed-peer", byteArrayOf(4)) }
                    assertFalse(slow.isCompleted, "One peer's failure must not tear down another pending delivery.")
                    val fast = async { transport.send("fast-peer", byteArrayOf(3)) }
                    fast.await()
                    assertFalse(slow.isCompleted)
                    transport.approve("control-peer")
                    slow.await()
                }
            } finally {
                transport.close()
                directory.toFile().deleteRecursively()
            }
        }
}
