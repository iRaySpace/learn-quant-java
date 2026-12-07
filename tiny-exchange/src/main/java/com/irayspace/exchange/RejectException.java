package com.irayspace.exchange;

public class RejectException extends RuntimeException {

    private String code;

    public RejectException(String code) {
        this.code = code;
    }

    public String getCode() {
        return this.code;
    }

}
