package com.kotlinfoundation.koko.presentation.components.alerts;

import java.nio.file.Files;
import java.nio.file.Path;

/** Stand-in for the macOS alert executable, launched as a real child process on every JVM host. */
public final class AlertProcessFixture {
    public static void main(String[] args) throws Exception {
        if ((args.length != 1 && args.length != 2) || !"--show-system-alert".equals(args[args.length - 1])) {
            throw new IllegalArgumentException("Expected alert mode");
        }
        System.in.readAllBytes();
        if (args.length == 2) {
            Path marker = Path.of(args[0]);
            Path temporary = marker.resolveSibling("starting");
            Files.writeString(temporary, Long.toString(ProcessHandle.current().pid()));
            Files.move(temporary, marker, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            Thread.sleep(60_000);
        }
        System.out.print("{\"action\":\"primary\"}");
    }
}
