package com.helpmepatch.policy;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

@Component
public class PredicateRegistry {
    private final Map<String, Predicate<PolicyContext>> predicates = Map.of(
        "is_prod", ctx -> "prod".equals(ctx.state().env()),
        "is_non_prod", ctx -> !"prod".equals(ctx.state().env()),
        "deploy_frozen", ctx -> ctx.state().deployFrozen(),
        "scale_over_limit", ctx -> ctx.params().get("replicas") instanceof Number n
            && n.intValue() > 6
    );

    public boolean allMatch(List<String> names, PolicyContext ctx) {
        for (String name : names) {
            Predicate<PolicyContext> predicate = predicates.get(name);
            if (predicate == null) {
                throw new IllegalStateException("Unknown predicate: " + name);
            }
            if (!predicate.test(ctx)) {
                return false;
            }
        }
        return true;
    }

    public Set<String> names() {
        return predicates.keySet();
    }
}
