package com.huddle.nearby;

import com.google.security.cryptauth.lib.securegcm.D2DConnectionContext;
import com.google.security.cryptauth.lib.securegcm.Ukey2Handshake;
import com.google.security.cryptauth.lib.securegcm.Ukey2Handshake.HandshakeCipher;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** One ephemeral Nearby secure channel. The caller owns radio IO and connection acceptance. */
public final class SecurePeer {
    private static final int MAX_RECORD_BYTES = 1024 * 1024;
    private static final int MAX_LINE_BYTES = 8 + 4 * ((MAX_RECORD_BYTES + 2) / 3);
    private Ukey2Handshake handshake;
    private D2DConnectionContext channel;

    SecurePeer(String role) throws Exception {
        handshake = switch (role) {
            case "initiator" -> Ukey2Handshake.forInitiator(HandshakeCipher.P256_SHA512);
            case "responder" -> Ukey2Handshake.forResponder(HandshakeCipher.P256_SHA512);
            default -> throw new IllegalArgumentException();
        };
    }

    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IllegalArgumentException();
            new SecurePeer(args[0]).serve(new BufferedInputStream(System.in), System.out);
        } catch (Exception e) {
            System.out.print("error\n");
            System.out.flush();
            System.exit(1);
        }
    }

    private static String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(256);
        while (true) {
            int value = input.read();
            if (value == -1 && line.size() == 0) return null;
            if (value == '\r') {
                if (input.read() != '\n') throw new IOException("Invalid line ending");
                return line.toString(StandardCharsets.US_ASCII);
            }
            if (value == '\n') return line.toString(StandardCharsets.US_ASCII);
            if (value < 32 || value > 126 || line.size() >= MAX_LINE_BYTES) {
                throw new IOException("Invalid command line");
            }
            line.write(value);
        }
    }

    void serve(InputStream input, PrintStream output) throws Exception {
        String line;
        while ((line = readLine(input)) != null) {
            if (line.equals("close")) {
                output.print("ok\n");
                output.flush();
                return;
            }
            byte[] result = command(line);
            output.print(result == null ? "ok" : "ok " + Base64.getEncoder().encodeToString(result));
            output.write('\n');
            output.flush();
            if (output.checkError()) return;
        }
    }

    private byte[] command(String line) throws Exception {
        int separator = line.indexOf(' ');
        String name = separator < 0 ? line : line.substring(0, separator);
        boolean requiresData = name.equals("receive") || name.equals("encode") || name.equals("decode");
        if (requiresData != (separator >= 0)) throw new IllegalArgumentException();
        byte[] data = requiresData ? Base64.getDecoder().decode(line.substring(separator + 1)) : null;
        if (data != null && data.length > MAX_RECORD_BYTES) throw new IllegalArgumentException();
        if ((name.equals("encode") || name.equals("decode")) && channel == null) {
            throw new IllegalStateException("Connection requires acceptance");
        }
        return switch (name) {
            case "next" -> handshake.getNextHandshakeMessage();
            case "receive" -> {
                handshake.parseHandshakeMessage(data);
                yield null;
            }
            case "verification" -> handshake.getVerificationString(32);
            case "accept" -> {
                handshake.verifyHandshake();
                channel = handshake.toConnectionContext();
                handshake = null;
                yield null;
            }
            case "encode" -> channel.encodeMessageToPeer(data);
            case "decode" -> channel.decodeMessageFromPeer(data);
            default -> throw new IllegalArgumentException();
        };
    }
}
