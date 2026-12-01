package com.helpmepatch.policy;

import java.util.List;

public record PolicyConfig(String version, List<PolicyRule> rules) {
}
