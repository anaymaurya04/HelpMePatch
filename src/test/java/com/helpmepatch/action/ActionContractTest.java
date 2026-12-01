package com.helpmepatch.action;

import com.helpmepatch.domain.RiskTier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActionContractTest {
    @Test
    void a_fake_action_can_implement_every_method() {
        Action a = new Action() {
            public String name() { return "fake"; }
            public RiskTier riskTier(Map<String, Object> p) { return RiskTier.READ; }
            public boolean compensable() { return false; }
            public List<ParamSpec> requiredParams() { return List.of(); }
            public Preconditions check(Ctx c, Map<String, Object> p) { return Preconditions.pass(); }
            public Map<String, Object> snapshot(Ctx c, Map<String, Object> p) { return Map.of(); }
            public ActionResult execute(Ctx c, Map<String, Object> p, String k) { return ActionResult.ok(Map.of()); }
            public boolean reconcile(Ctx c, Map<String, Object> p, Map<String, Object> b) { return false; }
            public VerifyResult verify(Ctx c, Map<String, Object> p) { return VerifyResult.pass("ok"); }
            public ActionResult compensate(Ctx c, Map<String, Object> p, Map<String, Object> b, String k) {
                return ActionResult.ok(Map.of());
            }
        };
        assertThat(a.name()).isEqualTo("fake");
        assertThat(a.verify(new Ctx("s", "r", "st", 0, false), Map.of()).passed()).isTrue();
    }

    @Test
    void param_spec_factories_carry_constraints() {
        assertThat(ParamSpec.string("service", true).type()).isEqualTo(ParamType.STRING);
        assertThat(ParamSpec.integer("replicas", true, 1, 20).max()).isEqualTo(20);
        assertThat(ParamSpec.enumOf("env", true, "prod", "staging").allowed())
            .containsExactlyInAnyOrder("prod", "staging");
    }
}
