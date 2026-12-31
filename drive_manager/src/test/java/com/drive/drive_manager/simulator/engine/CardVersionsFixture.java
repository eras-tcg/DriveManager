package com.drive.drive_manager.simulator.engine;

import java.io.IOException;

/** Versions of the cards for the tests of other packages. */
public final class CardVersionsFixture {

    private CardVersionsFixture() {}

    /** Another set of the same cards, as if published. */
    public static CardSet sameCardsAgain() {
        return new CardSet(CardFiles.load());
    }

    /** The image's cards under that number and id, with nothing published. */
    public static CardVersions of(long number, String id) {
        PublishedCards.Cards own = new PublishedCards.Cards(CardFiles.bundle(), CardFiles.load(), number, id, false);
        return new CardVersions(own, CardSets.latest(), new PublishedCards.Source("0123456789abcdef", "https://site.invalid", url -> {
            throw new PublishedCards.Missing(url);
        }), null);
    }
}
