package com.drive.drive_manager.simulator.json;

import com.drive.drive_manager.simulator.engine.PendingEffect;
import com.drive.drive_manager.simulator.engine.Prompt;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** "delayed" travels only for a delayed effect: what the players received before stays the same for every other one. */
class DelayedJsonTest {

    private final JsonMapper json = SimulatorJson.configure(JsonMapper.builder()).build();

    @Test
    void onlyADelayedEffectSaysSo() {
        PendingEffect link = new PendingEffect();
        assertThat(json.writeValueAsString(link)).doesNotContain("delayed");
        link.setDelayed(true);
        assertThat(json.writeValueAsString(link)).contains("\"delayed\":true");

        Prompt prompt = new Prompt();
        assertThat(json.writeValueAsString(prompt)).doesNotContain("delayed");
        prompt.setDelayed(true);
        assertThat(json.writeValueAsString(prompt)).contains("\"delayed\":true");

        assertThat(json.writeValueAsString(new Prompt.OfferedEffect("e", "s", "n", "l", "t", null, null, false))).doesNotContain("delayed");
        assertThat(json.writeValueAsString(new Prompt.OfferedEffect("e", "s", "n", "l", "t", null, null, true))).contains("\"delayed\":true");
    }
}
