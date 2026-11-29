package com.drive.drive_manager.controller;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The cards' API image paths of before only redirect to the public address. */
class CardImageRedirectsTest {

    @Test
    void anImageRedirectsAndAMissingOneIsNotFound() {
        var found = CardArtController.redirect(Optional.of("https://pub.r2.dev/card-render/m1/5.jpeg"));
        assertThat(found.getStatusCode().value()).isEqualTo(302);
        assertThat(found.getHeaders().getLocation()).hasToString("https://pub.r2.dev/card-render/m1/5.jpeg");
        assertThat(CardArtController.redirect(Optional.empty()).getStatusCode().value()).isEqualTo(404);
    }
}
