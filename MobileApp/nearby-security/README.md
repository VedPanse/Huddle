# Nearby desktop secure channel

Windows and Linux use the same UKEY2 P256/SHA-512 handshake and authenticated, ordered D2D records as the pinned Apple Nearby SDK. Each peer connection starts a fresh Java process. It reads only stdin and writes only stdout. The caller owns the Bluetooth socket, comparison of verification tokens, acceptance by both endpoints and Huddle's separate invitation flow.

Run `mvn package` with a JDK 17 or newer. Maven generates the protobuf bindings, runs the tests and produces `target/nearby-security.jar` with its runtime dependencies. The desktop packager includes a Java runtime and the jar. Running a packaged channel requires no download.

Start the jar with the single argument `initiator` or `responder`. Commands are ASCII lines. Use `next` to generate the next handshake record and `receive BASE64` for the peer's record. After all three handshake records, `verification` returns the 32-byte authentication string. Use `accept` only after the connection owner accepts the handshake. `encode BASE64` and `decode BASE64` operate on records in sequence. `close` or EOF destroys the session. Replies are `ok`, `ok BASE64` or terminal `error`. The peer enforces a 1 MiB record limit. Invalid sequencing, replay and failed authentication terminate the process.

The Java source under `src/main/java/com/google` and `src/main/proto` matches Google's [UKEY2 revision 10fc737](https://github.com/google/ukey2/tree/10fc737aa901e873a3367e7e26b88eb01cd55d69) and the copy in [Huddle's pinned Nearby SDK](https://github.com/google/nearby/tree/a2ba4a485152f4ea648e56ab09d4a1a27311487b/third_party/ukey2). Upstream license and notice files are included in `META-INF/ukey2`.

For byte-level interoperability testing against an independent implementation, run `python3 test_native_interop.py target/nearby-security.jar /path/to/ukey2_shell` with Google's upstream C++ test shell. This tests both connection roles, compares the verification strings and exchanges multiple encrypted binary records in each direction.
