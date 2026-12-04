package com.helpmepatch.shop;

public class ShopRuntimeException extends RuntimeException {
    public ShopRuntimeException(String message) {
        super(message);
    }

    public ShopRuntimeException(String message, Throwable cause) {
        super(message, cause);
    }
}
