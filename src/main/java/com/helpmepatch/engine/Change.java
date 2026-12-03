package com.helpmepatch.engine;

import java.util.Map;

public record Change(String field, Object from, Object to) {
}
