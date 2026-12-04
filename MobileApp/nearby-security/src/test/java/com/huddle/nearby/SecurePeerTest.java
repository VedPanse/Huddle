package com.huddle.nearby;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.security.SignatureException;
import java.util.Base64;
import org.junit.Test;

public class SecurePeerTest {
    private final SecurePeer client = new SecurePeer("initiator");
    private final SecurePeer server = new SecurePeer("responder");

    public SecurePeerTest() throws Exception {}

    private static String command(SecurePeer peer, String request) throws Exception {
        var output = new ByteArrayOutputStream();
        peer.serve(new ByteArrayInputStream((request + "\r\n").getBytes(StandardCharsets.US_ASCII)),
                new PrintStream(output, true, StandardCharsets.US_ASCII));
        String response = output.toString(StandardCharsets.US_ASCII).stripTrailing();
        if (response.equals("ok")) return "";
        if (!response.startsWith("ok ")) throw new AssertionError("Invalid response");
        return response.substring(3);
    }

    private void handshake() throws Exception {
        command(server, "receive " + command(client, "next"));
        command(client, "receive " + command(server, "next"));
        command(server, "receive " + command(client, "next"));
    }

    private void connect() throws Exception {
        handshake();
        String clientToken = command(client, "verification");
        assertEquals(32, Base64.getDecoder().decode(clientToken).length);
        assertEquals(clientToken, command(server, "verification"));
        command(client, "accept");
        command(server, "accept");
    }

    @Test public void recordsTravelBothWaysAndReplayIsRejected() throws Exception {
        connect();
        String message = "AP8KYQ==";
        String ciphertext = command(client, "encode " + message);
        assertFalse(ciphertext.equals(message));
        assertEquals(message, command(server, "decode " + ciphertext));
        assertEquals(message, command(client, "decode " + command(server, "encode " + message)));
        assertThrows(SignatureException.class, () -> command(server, "decode " + ciphertext));
    }

    @Test public void corruptRecordIsRejected() throws Exception {
        connect();
        byte[] ciphertext = Base64.getDecoder().decode(command(client, "encode YQ=="));
        ciphertext[ciphertext.length - 1] ^= 1;
        assertThrows(SignatureException.class, () ->
                command(server, "decode " + Base64.getEncoder().encodeToString(ciphertext)));
    }

    @Test public void verificationIsRequiredBeforeAcceptance() throws Exception {
        handshake();
        assertThrows(IllegalStateException.class, () -> command(client, "accept"));
    }

    @Test public void applicationBytesRequireAcceptedSecureChannel() throws Exception {
        handshake();
        command(client, "verification");
        assertThrows(IllegalStateException.class, () -> command(client, "encode YQ=="));
    }
}
