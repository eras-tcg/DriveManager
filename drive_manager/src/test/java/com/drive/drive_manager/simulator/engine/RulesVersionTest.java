package com.drive.drive_manager.simulator.engine;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("basic")
class RulesVersionTest {

    /** The logs kept before the cards were published apart carry the sum of the card files: it must stay the same. */
    @Test
    void theCardsInUseSumUpAsTheirFilesDid() throws Exception {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:cards/**/*.json");
        Arrays.sort(files, Comparator.comparing(f -> String.valueOf(f.getFilename())));
        MessageDigest sum = MessageDigest.getInstance("SHA-256");
        for (Resource f : files) sum.update(f.getContentAsByteArray());
        assertThat(files).isNotEmpty();
        assertThat(CardVersions.process().latest().rules()).isEqualTo(HexFormat.of().formatHex(sum.digest()).substring(0, 16));
    }

    @Test
    void otherCardsAreOtherRules() {
        String one = "{\"format\":\"eras-card-bundle/1\",\"files\":[{\"path\":\"E1/a.json\",\"text\":\"a\"}]}";
        assertThat(PublishedCards.rulesOf(one)).isNotEqualTo(PublishedCards.rulesOf(one.replace("\"a\"}", "\"b\"}")));
    }
}
