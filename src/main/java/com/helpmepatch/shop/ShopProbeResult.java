package com.helpmepatch.shop;

import java.math.BigDecimal;

public record ShopProbeResult(String sampleId, int requests, int failures,
                              BigDecimal errorRate, String releaseSha) {
}
