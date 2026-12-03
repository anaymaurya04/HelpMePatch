package com.helpmepatch.engine;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Component
public class DiffBuilder {
    private static final Set<String> EPHEMERAL = Set.of("error_rate", "updated_at");

    public List<Change> diff(Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> left = before == null ? Map.of() : before;
        Map<String, Object> right = after == null ? Map.of() : after;
        Set<String> fields = new LinkedHashSet<>(left.keySet());
        fields.addAll(right.keySet());
        fields.removeAll(EPHEMERAL);

        List<Change> changes = new ArrayList<>();
        for (String field : fields) {
            Object from = left.get(field);
            Object to = right.get(field);
            if (!Objects.equals(from, to)) {
                changes.add(new Change(field, from, to));
            }
        }
        return changes;
    }
}
