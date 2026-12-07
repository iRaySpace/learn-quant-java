package com.irayspace.exchange;

import java.net.Socket;

public class Session {

    private Socket socket;

    public Session(Socket socket) {
        this.socket = socket;
    }

    public void send(String line) {

    }

    public boolean isOpen() {
        return this.socket.isConnected();
    }

}
