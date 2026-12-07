package com.irayspace.exchange;

public class ClientHandler implements Runnable {

    private Session session;

    public ClientHandler(Session session) {
        this.session = session;
    }

    @Override
    public void run() {
        System.out.println("Starting ClientHandler...");
    }

}
