#!/usr/bin/env python3
import argparse
import selectors
import socket
import sys
import threading
import time
from contextlib import suppress


TRANSIENT_SOCKET_ERRORS = (
    BrokenPipeError,
    ConnectionResetError,
    ConnectionAbortedError,
    TimeoutError,
    OSError,
)


def close_socket(sock: socket.socket) -> None:
    with suppress(Exception):
        sock.shutdown(socket.SHUT_RDWR)
    with suppress(Exception):
        sock.close()


def bridge(left: socket.socket, right: socket.socket) -> None:
    selector = selectors.DefaultSelector()
    selector.register(left, selectors.EVENT_READ, right)
    selector.register(right, selectors.EVENT_READ, left)
    try:
        while True:
            for key, _ in selector.select():
                source = key.fileobj
                target = key.data
                try:
                    data = source.recv(65536)
                    if not data:
                        return
                    target.sendall(data)
                except TRANSIENT_SOCKET_ERRORS as exc:
                    print(f"connection closed: {type(exc).__name__}: {exc}", file=sys.stderr, flush=True)
                    return
    finally:
        selector.close()
        close_socket(left)
        close_socket(right)


def handle_client(client: socket.socket, target_host: str, target_port: int) -> None:
    try:
        upstream = socket.create_connection((target_host, target_port), timeout=5)
    except TRANSIENT_SOCKET_ERRORS as exc:
        print(f"upstream connect failed: {type(exc).__name__}: {exc}", file=sys.stderr, flush=True)
        close_socket(client)
        return

    bridge(client, upstream)


def serve(bind_host: str, bind_port: int, target_host: str, target_port: int) -> None:
    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind((bind_host, bind_port))
    server.listen(64)
    print(f"forwarding {bind_host}:{bind_port} -> {target_host}:{target_port}", flush=True)
    try:
        while True:
            try:
                client, _ = server.accept()
            except TRANSIENT_SOCKET_ERRORS as exc:
                print(f"accept failed: {type(exc).__name__}: {exc}", file=sys.stderr, flush=True)
                time.sleep(1)
                continue

            thread = threading.Thread(
                target=handle_client,
                args=(client, target_host, target_port),
                daemon=True,
            )
            thread.start()
    finally:
        close_socket(server)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--bind-host", required=True)
    parser.add_argument("--bind-port", type=int, required=True)
    parser.add_argument("--target-host", default="127.0.0.1")
    parser.add_argument("--target-port", type=int, required=True)
    args = parser.parse_args()
    serve(args.bind_host, args.bind_port, args.target_host, args.target_port)


if __name__ == "__main__":
    main()
