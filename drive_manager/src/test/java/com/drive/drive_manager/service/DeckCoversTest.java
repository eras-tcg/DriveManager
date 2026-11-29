package com.drive.drive_manager.service;

import com.drive.drive_manager.dto.DeckList;
import com.drive.drive_manager.dto.DriveCard;
import com.drive.drive_manager.repository.DriveCardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A deck's cover shows its card's current picture, whatever address it was saved with. */
class DeckCoversTest {

    private static final String R2 = "https://pub.r2.dev";
    private DeckCovers covers;
    private final List<DriveCard> records = new ArrayList<>();

    @BeforeEach
    void setUp() {
        DriveCardRepository repo = mock(DriveCardRepository.class);
        when(repo.findAllById(anyIterable())).thenAnswer(call -> {
            List<String> ids = new ArrayList<>();
            ((Iterable<?>) call.getArgument(0)).forEach(id -> ids.add((String) id));
            return records.stream().filter(d -> ids.contains(d.getId())).toList();
        });
        when(repo.findByRenderOfIn(anyCollection())).thenAnswer(call -> {
            Collection<?> ids = call.getArgument(0);
            return records.stream().filter(d -> d.getRenderOf() != null && ids.contains(d.getRenderOf())).toList();
        });
        covers = new DeckCovers(repo, R2);

        DriveCard drive = new DriveCard("drive1", "E1-B01.jpg", "A", 1, "B", "E1", null, null);
        drive.setRenderOf("m1");
        drive.setRenderKey("card-render/m1/9.jpeg");
        DriveCard web = new DriveCard("web-m2", null, "B", 2, "B", "E1", null, null, DriveCard.WEB);
        web.setRenderKey("card-render/m2/7.jpeg");
        records.addAll(List.of(drive, web));
    }

    private static DeckList deck(String cover) {
        DeckList d = new DeckList();
        d.setDeckImage(cover);
        return d;
    }

    @Test
    void everyKindOfCardAddressBecomesTheCardsCurrentImage() {
        DeckList driveFile = deck(R2 + "/cards/drive1.jpg?v=3");
        DeckList apiRender = deck("/api/cards/m2/render?v=1");
        DeckList oldRender = deck(R2 + "/card-render/m1/1.jpeg");
        DeckList other = deck("https://elsewhere/cover.png");
        DeckList none = deck(null);

        covers.fill(Arrays.asList(driveFile, apiRender, oldRender, other, none, null));

        assertThat(driveFile.getDeckImage()).isEqualTo(R2 + "/card-render/m1/9.jpeg");
        assertThat(apiRender.getDeckImage()).isEqualTo(R2 + "/card-render/m2/7.jpeg");
        assertThat(oldRender.getDeckImage()).isEqualTo(R2 + "/card-render/m1/9.jpeg");
        assertThat(other.getDeckImage()).isEqualTo("https://elsewhere/cover.png");
        assertThat(none.getDeckImage()).isNull();
    }

    @Test
    void aCardThatIsGoneLeavesTheCoverAsSaved() {
        DeckList gone = deck(R2 + "/cards/nope.jpg");
        covers.fill(gone);
        assertThat(gone.getDeckImage()).isEqualTo(R2 + "/cards/nope.jpg");
    }

    @Test
    void onlyCardAddressesAreRecognized() {
        assertThat(DeckCovers.refOf("/api/cards/m1/render")).isEqualTo(new DeckCovers.Ref(null, "m1"));
        assertThat(DeckCovers.refOf(R2 + "/card-render/m1/2.jpeg")).isEqualTo(new DeckCovers.Ref(null, "m1"));
        assertThat(DeckCovers.refOf(R2 + "/cards/abc_D-1.jpg")).isEqualTo(new DeckCovers.Ref("abc_D-1", null));
        assertThat(DeckCovers.refOf(R2 + "/cards-alt/m1.jpg")).isNull();
        assertThat(DeckCovers.refOf(R2 + "/editions/E1.jpg")).isNull();
    }
}
