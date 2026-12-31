package com.drive.drive_manager.simulator.catalog;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class ProgrammedCardsController {

    private final ProgrammedCards cards;

    public ProgrammedCardsController(ProgrammedCards cards) {
        this.cards = cards;
    }

    /** Cards the engine does not run in full (metadata id → what is missing), for the card catalog's warning. */
    @GetMapping("/api/simulator/unprogrammed")
    public ResponseEntity<Map<String, String>> unprogrammed() {
        return ResponseEntity.ok(cards.unprogrammed());
    }
}
