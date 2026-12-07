package com.irayspace.exchange;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class Server {

    public static void main(String[] args) throws IOException {
        // Accepting clients
        try (ServerSocket server = new ServerSocket(9000)) {
            while (true) {
                Socket socket = server.accept();
                Session session = new Session(socket);
                ClientHandler clientHandler = new ClientHandler(session);
                (new Thread(clientHandler)).start();
            }
        }
    }

}
