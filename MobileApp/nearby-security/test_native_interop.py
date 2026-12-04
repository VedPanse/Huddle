"""Compare the packaged Java peer with Google's C++ ukey2_shell built from the Apple checkout."""

import argparse
import base64
import struct
import subprocess
from contextlib import contextmanager
from pathlib import Path


@contextmanager
def peer(command):
    with subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as child:
        try:
            yield child
        finally:
            child.terminate()


def call_java(child, command, data=None):
    line = command.encode()
    if data is not None:
        line += b" " + base64.b64encode(data)
    child.stdin.write(line + b"\n")
    child.stdin.flush()
    reply = child.stdout.readline().rstrip(b"\r\n")
    if reply == b"ok":
        return None
    if not reply.startswith(b"ok "):
        raise ValueError("Java peer rejected command " + command)
    return base64.b64decode(reply[3:], validate=True)


def write_native(child, data):
    child.stdin.write(struct.pack(">I", len(data)) + data)
    child.stdin.flush()


def read_native(child):
    size = struct.unpack(">I", child.stdout.read(4))[0]
    if size > 1024 * 1024:
        raise ValueError("Oversized native output")
    data = child.stdout.read(size)
    if len(data) != size:
        raise EOFError("Incomplete native output")
    return data


def exchange(jar, shell, java_role):
    native_role = "responder" if java_role == "initiator" else "initiator"
    with peer(["java", "-jar", jar, java_role]) as desktop, peer(
        [shell, "--mode=" + native_role, "--verification_string_length=32"]
    ) as native:
        def from_java():
            write_native(native, call_java(desktop, "next"))

        def from_native():
            call_java(desktop, "receive", read_native(native))

        turns = (from_java, from_native) if java_role == "initiator" else (from_native, from_java)
        for turn in (*turns, turns[0]):
            turn()
        token = call_java(desktop, "verification")
        if len(token) != 32 or token != read_native(native):
            raise ValueError("Verification strings differ")
        write_native(native, b"ok")
        call_java(desktop, "accept")
        for message in (bytes(range(256)) * 2, b"second\x00record"):
            write_native(native, b"decrypt " + call_java(desktop, "encode", message))
            if read_native(native) != message:
                raise ValueError("C++ failed to decrypt")
            write_native(native, b"encrypt " + message)
            if call_java(desktop, "decode", read_native(native)) != message:
                raise ValueError("Java failed to decrypt")
        call_java(desktop, "close")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("shell", type=Path)
    args = parser.parse_args()
    for role in ("initiator", "responder"):
        exchange(args.jar.resolve(), args.shell.resolve(), role)
        print("Passed with Java " + role)
