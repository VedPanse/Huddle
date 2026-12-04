import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

/** Launches one packaged, radio-free Huddle fixture on an isolated desktop CI host. */
public final class DesktopLaunchSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !"true".equals(System.getenv("CI"))) {
            throw new IllegalArgumentException("Run in isolated CI: java DesktopLaunchSmoke.java <launcher> <report-directory>");
        }
        String host = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (!host.startsWith("windows") && !host.startsWith("linux")) {
            throw new IllegalStateException("This acceptance check targets Windows and Linux hosts.");
        }
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException("A desktop display is required; run Linux through xvfb-run.");
        }
        Path launcher = Path.of(args[0]).toAbsolutePath().normalize();
        Path output = Path.of(args[1]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(launcher)) throw new IllegalArgumentException("Packaged launcher is missing: " + launcher);
        Files.createDirectories(output);
        Path image = host.startsWith("windows") ? launcher.getParent() : launcher.getParent().getParent();
        Path release = List.of(image.resolve("runtime/release"), image.resolve("lib/runtime/release")).stream()
            .filter(Files::isRegularFile).findFirst().orElseThrow(() -> new IllegalStateException("Packaged runtime metadata is missing."));
        String javaVersion = Files.readAllLines(release).stream().filter(line -> line.startsWith("JAVA_VERSION="))
            .findFirst().orElseThrow().substring("JAVA_VERSION=".length()).replace("\"", "");
        if (Runtime.Version.parse(javaVersion).feature() < 21) {
            throw new IllegalStateException("FileKit requires a Java 21+ packaged runtime; found " + javaVersion);
        }
        // A desktop shortcut may start the app anywhere. Resource and runtime lookup must follow the launcher.
        var builder = new ProcessBuilder(launcher.toString()).directory(output.toFile());
        builder.environment().put("HUDDLE_NEARBY_DEMO", "1");
        String existingOptions = builder.environment().getOrDefault("JAVA_TOOL_OPTIONS", "");
        builder.environment().put("JAVA_TOOL_OPTIONS", existingOptions + " -Dskiko.renderApi=SOFTWARE");
        builder.redirectErrorStream(true).redirectOutput(output.resolve("launcher.log").toFile());
        Process child = builder.start();
        try {
            if (child.waitFor(Duration.ofSeconds(15).toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Packaged Huddle exited during startup: " + child.exitValue()
                    + "\n" + Files.readString(output.resolve("launcher.log")));
            }
            var bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .getDefaultConfiguration().getBounds();
            BufferedImage capture = new Robot().createScreenCapture(bounds);
            if (!ImageIO.write(capture, "png", output.resolve("desktop.png").toFile())) {
                throw new IllegalStateException("No PNG encoder is available for desktop evidence.");
            }
            String report = "{\n  \"startupSurvived\": true,\n  \"fixture\": \"nearby-demo\",\n"
                + "  \"renderer\": \"software\",\n  \"packagedJavaVersion\": \"" + javaVersion + "\",\n"
                + "  \"screenWidth\": " + bounds.width + ",\n  \"screenHeight\": " + bounds.height + "\n}\n";
            Files.writeString(output.resolve("report.json"), report);
            System.out.println("Packaged Huddle remained running with Java " + javaVersion + "; desktop evidence captured.");
        } finally {
            // Only the process started by this probe is stopped. The fixture never starts radios or saves user work.
            child.destroy();
            if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
    }
}
