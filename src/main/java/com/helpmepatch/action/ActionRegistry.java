package com.helpmepatch.action;

import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ActionRegistry {
    private final Map<String, Action> byName;

    public ActionRegistry(List<Action> actions) {
        this.byName = actions.stream().collect(Collectors.toUnmodifiableMap(
            Action::name, Function.identity(), (a, b) -> {
                throw new IllegalStateException("Duplicate action name: " + a.name());
            }));
    }

    public Optional<Action> get(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    public List<Action> all() {
        return byName.values().stream().sorted(Comparator.comparing(Action::name)).toList();
    }

    public Set<String> enabledNames() {
        return byName.keySet();
    }
}
