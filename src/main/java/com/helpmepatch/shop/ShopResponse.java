package com.helpmepatch.shop;

public record ShopResponse(int status, String contentType, String module, byte[] body,
                           long latencyMs) {
}
