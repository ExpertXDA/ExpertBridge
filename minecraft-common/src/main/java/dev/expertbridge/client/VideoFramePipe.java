package dev.expertbridge.client;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** Bulk pixel transfer from one local capture/codec process. Control still travels over stdin. */
final class VideoFramePipe implements AutoCloseable {
    private final ServerSocket listener = new ServerSocket();
    private final int timeout;
    private Socket socket;
    private DataInputStream input;
    private boolean closed;

    VideoFramePipe(int timeout) throws IOException {
        this.timeout = timeout;
        try {
            listener.setReceiveBufferSize(1 << 20);
            listener.setSoTimeout(timeout);
            listener.bind(new InetSocketAddress("127.0.0.1", 0), 1);
        } catch (IOException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    int port() { return listener.getLocalPort(); }

    private DataInputStream connect() throws IOException {
        var peer = listener.accept();
        synchronized (this) {
            if (closed) {
                peer.close();
                throw new IOException("Video frame pipe was closed");
            }
            socket = peer;
            listener.close();
            peer.setSoTimeout(timeout);
            return new DataInputStream(peer.getInputStream());
        }
    }

    void read(byte[] pixels) throws IOException {
        if (input == null) input = connect();
        input.readFully(pixels);
    }

    @Override public synchronized void close() {
        closed = true;
        try { listener.close(); } catch (IOException ignored) { }
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }
}
