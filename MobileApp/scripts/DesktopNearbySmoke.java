import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Runs the installed helper and its bundled crypto process without issuing a Bluetooth start. */
final class DesktopNearbySmoke {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Set<String> READY_FIELDS = Set.of(
        "\"type\":\"ready\"",
        "\"mode\":\"ble\"",
        "\"revision\":\"a2ba4a485152f4ea648e56ab09d4a1a27311487b\"",
        "\"delivery_ack\":true"
    );

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Pass the packaged nearby resource directory");
        Path directory = Path.of(args[0]).toAbsolutePath();
        String suffix = System.getProperty("os.name").startsWith("Windows") ? ".exe" : "";
        Path helper = executable(directory.resolve("huddle-nearby-bridge" + suffix));
        Path java = executable(directory.resolve("runtime/bin/java" + suffix));
        Path jar = directory.resolve("nearby-security.jar");
        if (!Files.isRegularFile(jar)) throw new IOException("Missing bundled Nearby security jar: " + jar);

        String ready = exchange(List.of(helper.toString(), "--enable-radio", "--service-id",
            "com.kotlinfoundation.koko.huddle.nearby.v3", "--max-endpoint-info-bytes", "120",
            "--max-payload-bytes", "24576"), "");
        String compact = ready.replace(" ", "").replace("\t", "");
        if (!compact.startsWith("{") || !compact.endsWith("}")) throw new IOException("Invalid helper readiness");
        String[] fields = compact.substring(1, compact.length() - 1).split(",");
        if (!Set.copyOf(Arrays.asList(fields)).equals(READY_FIELDS) || fields.length != READY_FIELDS.size()) {
            throw new IOException("Unexpected helper readiness: " + ready);
        }

        String hello = exchange(List.of(java.toString(), "-jar", jar.toString(), "initiator"), "next\n");
        if (!hello.startsWith("ok ") || Base64.getDecoder().decode(hello.substring(3)).length == 0) {
            throw new IOException("Bundled Nearby crypto failed to create a UKEY2 handshake");
        }
        System.out.println("Packaged Nearby bridge reported BLE readiness and its bundled UKEY2 runtime generated a handshake.");
    }

    private static Path executable(Path file) throws IOException {
        if (!Files.isRegularFile(file) || !Files.isExecutable(file)) throw new IOException("Missing executable: " + file);
        return file;
    }

    private static String exchange(List<String> command, String input) throws Exception {
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            var output = process.getOutputStream();
            output.write(input.getBytes(StandardCharsets.US_ASCII));
            output.flush();
            var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
            String result = CompletableFuture.supplyAsync(() -> {
                try {
                    return reader.readLine();
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }).get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            output.close();
            if (!process.waitFor(TIMEOUT.toSeconds(), TimeUnit.SECONDS)) throw new IOException("Packaged process did not exit on EOF");
            if (result == null || process.exitValue() != 0 || reader.readLine() != null) {
                throw new IOException("Unexpected packaged process output or exit status " + process.exitValue());
            }
            return result;
        } finally {
            process.destroyForcibly();
        }
    }
}
