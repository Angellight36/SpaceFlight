package com.angellight.spacegame.network.transport;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Objects;

/** Persistent TCP endpoint. A listener can have multiple peers and a client has one. */
public final class TcpTransport extends QueuedTransport {
    private static final int CONNECT_TIMEOUT_MILLIS = 10_000;
    private static final int OUTBOX_CAPACITY = 256;
    private final ServerSocket listener;
    private final InetSocketAddress localAddress;

    private TcpTransport(TransportOptions options, ServerSocket listener, InetSocketAddress localAddress) {
        super(options, new Object());
        this.listener = listener;
        this.localAddress = localAddress;
    }

    /** Binds and starts accepting connections. Port zero requests an available port. */
    public static TcpTransport listen(InetSocketAddress address, TransportOptions options) throws IOException {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(options, "options");
        ServerSocket server = new ServerSocket();
        try {
            server.bind(address);
            TcpTransport transport = new TcpTransport(options, server, (InetSocketAddress) server.getLocalSocketAddress());
            worker("SpaceFlight TCP accept", transport::acceptConnections).start();
            return transport;
        } catch (IOException | RuntimeException failure) {
            closeSocket(server);
            throw failure;
        }
    }

    /** Opens one persistent connection, with a ten-second connection timeout. */
    public static TcpTransport connect(InetSocketAddress address, TransportOptions options) throws IOException {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(options, "options");
        Socket socket = new Socket();
        try {
            socket.connect(address, CONNECT_TIMEOUT_MILLIS);
            TcpTransport transport = new TcpTransport(options, null, (InetSocketAddress) socket.getLocalSocketAddress());
            transport.attachSocket(socket);
            return transport;
        } catch (IOException | RuntimeException failure) {
            closeSocket(socket);
            throw failure;
        }
    }

    /** Returns the bound listener or client address, including the assigned port. */
    public InetSocketAddress localAddress() { return localAddress; }

    private void acceptConnections() {
        while (true) {
            Socket socket;
            try {
                socket = listener.accept();
            } catch (IOException failure) {
                synchronized (lock) {
                    if (!closed) {
                        addEvent(new TransportEvent.ListenerFailure(failure.toString()));
                        close();
                    }
                }
                return;
            }
            try {
                attachSocket(socket);
            } catch (SocketException failure) {
                closeSocket(socket);
            }
        }
    }

    private void attachSocket(Socket socket) throws SocketException {
        synchronized (lock) {
            if (closed) {
                closeSocket(socket);
                return;
            }
            long id = nextConnectionId();
            socket.setTcpNoDelay(options.tcpNoDelay());
            TcpLink link = new TcpLink(id, socket);
            attach(id, link);
            link.start();
        }
    }

    @Override
    void closeListener() {
        if (listener != null) closeSocket(listener);
    }

    private static Thread worker(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        return thread;
    }

    private static void closeSocket(java.io.Closeable socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Shutdown continues for the other connections.
        }
    }

    private final class TcpLink implements Link {
        private final long id;
        private final Socket socket;
        private final TcpOutbox outbox = new TcpOutbox(OUTBOX_CAPACITY);
        private final int sendBuffer;
        private final int receiveBuffer;
        private volatile long queueNanos;
        private volatile long flushNanos;
        private volatile long snapshotQueueNanos;
        private final Thread reader;
        private final Thread writer;

        private TcpLink(long id, Socket socket) throws SocketException {
            this.id = id;
            this.socket = socket;
            sendBuffer = socket.getSendBufferSize();
            receiveBuffer = socket.getReceiveBufferSize();
            reader = worker("SpaceFlight TCP read " + id, this::read);
            writer = worker("SpaceFlight TCP write " + id, this::write);
        }

        private void start() {
            reader.start();
            writer.start();
        }

        @Override
        public boolean enqueue(String text, byte[] encoded) {
            return outbox.offer(encoded, System.nanoTime());
        }

        @Override
        public boolean replaceLatest(String text, byte[] encoded) {
            return outbox.offerLatest(encoded, System.nanoTime());
        }

        @Override
        public LinkStatistics statistics() {
            return new LinkStatistics(outbox.depth(), outbox.peak(), sendBuffer, receiveBuffer, queueNanos, flushNanos, snapshotQueueNanos);
        }

        @Override
        public void close() {
            closeSocket(socket);
            writer.interrupt();
            outbox.close();
        }

        private void read() {
            try {
                BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
                while (true) {
                    PacketFraming.Decoded frame = PacketFraming.readFrame(input, options.maxPayloadBytes());
                    if (frame == null) {
                        disconnect(id, "Peer closed the connection");
                        return;
                    }
                    receive(id, frame.text(), frame.bytes());
                }
            } catch (PacketFraming.MalformedFrame malformed) {
                disconnect(id, "Malformed frame: " + malformed.getMessage());
            } catch (IOException failure) {
                disconnect(id, "Read failed: " + failure.getMessage());
            }
        }

        private void write() {
            try {
                BufferedOutputStream output = new BufferedOutputStream(socket.getOutputStream());
                while (!Thread.currentThread().isInterrupted()) {
                    TcpOutbox.Frame frame = outbox.take();
                    if (frame == null) return;
                    long start = System.nanoTime();
                    queueNanos = start - frame.enqueuedNanos();
                    if (frame.snapshot()) snapshotQueueNanos = queueNanos;
                    PacketFraming.write(output, frame.payload());
                    flushNanos = System.nanoTime() - start;
                    countSent(frame.payload().length);
                }
            } catch (IOException failure) {
                disconnect(id, "Write failed: " + failure.getMessage());
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }
    }

}
