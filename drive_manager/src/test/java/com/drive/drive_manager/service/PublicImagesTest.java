package com.drive.drive_manager.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The data keeps keys; their addresses are the bucket's public one, composed in one place. */
class PublicImagesTest {

    @BeforeEach
    void setUp() {
        PublicImages.setBase("https://pub.r2.dev/");
    }

    @AfterEach
    void tearDown() {
        PublicImages.setBase("");
    }

    @Test
    void aKeyIsReadAsItsPublicAddress() {
        assertThat(PublicImages.url("card-render/m1/5.jpeg")).isEqualTo("https://pub.r2.dev/card-render/m1/5.jpeg");
        assertThat(PublicImages.url(null)).isNull();
        assertThat(PublicImages.url("")).isEmpty();
    }

    @Test
    void anAddressIsLeftAsItIsButTheEditionsOldApiPathBecomesPublic() {
        assertThat(PublicImages.url("https://elsewhere/x.png")).isEqualTo("https://elsewhere/x.png");
        assertThat(PublicImages.url("data:image/png;base64,AA")).startsWith("data:");
        assertThat(PublicImages.url("/api/cards/m1/render?v=1")).isEqualTo("/api/cards/m1/render?v=1");
        assertThat(PublicImages.url("/api/drive/editions/image/ST1-1.jpeg")).isEqualTo("https://pub.r2.dev/editions/ST1-1.jpeg");
    }

    @Test
    void anAddressOfTheBucketIsKeptAsItsKey() {
        assertThat(PublicImages.key("https://pub.r2.dev/cards-alt/m1.jpg?v=12")).isEqualTo("cards-alt/m1.jpg");
        assertThat(PublicImages.key("/api/drive/editions/image/ST1-1.jpeg")).isEqualTo("editions/ST1-1.jpeg");
        assertThat(PublicImages.key("editions/E1-2.png")).isEqualTo("editions/E1-2.png");
        assertThat(PublicImages.key("https://elsewhere/x.png")).isEqualTo("https://elsewhere/x.png");
        // Round trip
        assertThat(PublicImages.url(PublicImages.key("https://pub.r2.dev/editions/E1-2.png"))).isEqualTo("https://pub.r2.dev/editions/E1-2.png");
    }
}
