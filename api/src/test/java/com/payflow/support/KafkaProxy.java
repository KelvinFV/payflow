package com.payflow.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashSet;
import java.util.Set;

/**
 * Repassa as conexões da api ao Kafka de teste. Cortar o proxy tira o Kafka do ar só para a api, sem
 * parar o contêiner compartilhado nem perder o que já está no tópico.
 */
final class KafkaProxy {

    private final ServerSocket server;
    private final Set<Socket> open = new HashSet<>();

    private String targetHost;
    private int targetPort;
    private boolean cut;

    KafkaProxy() {
        try {
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread.ofVirtual().start(this::acceptAll);
    }

    /** Em número, e não "localhost", que no Windows também leva ao IPv6 e atrasa cada conexão recusada. */
    String address() {
        return "127.0.0.1:" + server.getLocalPort();
    }

    synchronized void forwardTo(String host, int port) {
        targetHost = host;
        targetPort = port;
    }

    synchronized void cut() {
        cut = true;
        open.forEach(KafkaProxy::close);
        open.clear();
    }

    synchronized void restore() {
        cut = false;
    }

    private void acceptAll() {
        while (true) {
            try {
                connect(server.accept());
            } catch (IOException _) {
                // A conexão já caiu ou o Kafka a recusou; o cliente tenta de novo
            }
        }
    }

    private synchronized void connect(Socket client) throws IOException {
        if (cut || targetHost == null) {
            close(client);
            return;
        }
        Socket kafka;
        try {
            kafka = new Socket(targetHost, targetPort);
        } catch (IOException e) {
            close(client);
            throw e;
        }
        client.setTcpNoDelay(true);
        kafka.setTcpNoDelay(true);
        open.add(client);
        open.add(kafka);
        Thread.ofVirtual().start(() -> copy(client, kafka));
        Thread.ofVirtual().start(() -> copy(kafka, client));
    }

    private void copy(Socket from, Socket to) {
        try {
            from.getInputStream().transferTo(to.getOutputStream());
        } catch (IOException _) {
            // Um dos lados fechou
        } finally {
            close(from);
            close(to);
            synchronized (this) {
                open.remove(from);
                open.remove(to);
            }
        }
    }

    private static void close(Socket socket) {
        try {
            socket.close();
        } catch (IOException _) {
            // Já estava fechado
        }
    }
}
