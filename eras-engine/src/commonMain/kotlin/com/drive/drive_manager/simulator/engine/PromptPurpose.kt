package com.drive.drive_manager.simulator.engine

import kotlin.jvm.JvmStatic

/**
 * What a rules prompt asks for, sent to the clients as the prompt's `purpose` string ([id], the
 * constant's name). A prompt of a card's own effect carries none.
 */
enum class PromptPurpose {
    BLOCK,
    PROVOKE,
    ADVANCE,
    RITUAL,
    /** Evolución, Ascenso and Materialización from the hand: the summoner, then (Materialización) the material. */
    SPECIAL,
    /** "puedes agotar esta carta para reducir el coste especial" (Bosque Frondoso): asked before a special summon from the hand. */
    COST_TAP,
    SPECIAL_FRONT,
    /** Flambreik: "cuando esta carta fuera a invocar por Evolución: puedes enviar 5 de tus tributos [dragón]…". */
    SUMMONER_DISCOUNT,
    REINFORCE,
    LIFE_PLAY,
    ORDER,
    /** A card about to leave the field: its owner may replace it ("en su lugar"), or a card that pays it (Caballero Leal's hand card). */
    REPLACE,
    REPLACE_HAND,
    OPTIONAL,
    PRIORITY,
    REPLACE_MATERIALS,
    BLOCK_SWAP,
    ASCEND_ATTACK,
    /** "cuando esta carta fuera a ser ascendida: esta carta gana Furia 2" (Espada De Los Leones Dorados): shown to activate it. */
    ASCEND_GAIN,
    ASSAULT,
    DAMAGE_REPLACE,
    /** The materials of a special summon made instead of an ally's removal (EXO-91, SARS-2). */
    REPLACE_SUMMON,
    /** What pays a guard of allies (Albert Collier): 1 material of it and 1 card to sacrifice. */
    REPLACE_GUARD,
    /** Before the removal: the Recurso tributed and the one taken (Sarkhydrax), or the 2 tributed to play a utility of the hand (`summonerId`). */
    REPLACE_RESOURCES,
    /** Carnirex: the ally sacrificed to summon it ("summon-sacrifice|card|ally or -"). */
    SUMMON_SACRIFICE,
    /** The cards tributed instead of receiving damage (Estoque De Los Guerreros Jurados). */
    DAMAGE_TRIBUTE,
    /**
     * Enlace: a creature that entered the Línea frontal (`subjectId`) takes a position and may join a formation. `cards`: the Línea
     * frontal in order; `validIds`: options "pos:<index>" (that position, no formation) and "pos:<index>:<id>" (that position, joining the
     * formation of creature `id`, or forming one with it when it has none), `cardLabels` says each in words. None: it stays where it is.
     */
    FORMATION_ENTRY,
    /** "en su lugar, puedes colocar 1 aliado al tope de tus vidas bocabajo" (a link effect): the ally placed instead of the removal. */
    REPLACE_LIFE,
    /** "en su lugar, puedes agotar 1 de tus estructuras": the structure exhausted instead of the removal. */
    REPLACE_TAP,
    /** "en su lugar, puedes descartar 1 de sus materiales": the material discarded instead of the removal. */
    REPLACE_DISCARD,
    /**
     * "en su lugar, puedes sacrificar otro aliado [o una carta de tu mano]": the card sacrificed instead of the removal (`summonerId`: the
     * card that has the replacement).
     */
    REPLACE_SACRIFICE,
    /** "en su lugar, puedes destruir un aliado enlazado a esta carta": the member of its formation destroyed instead. */
    REPLACE_DESTROY,
    /** The end phase: apply one of your delayed effects, chain the end-of-turn effects, or pass (designer, 2026-11-29). */
    END_PHASE_CHOICE;

    /** The purpose string the prompt carries. */
    fun id(): String = name

    /** Whether `purpose` (a prompt's purpose string, maybe null) is this one. */
    fun `is`(purpose: String?): Boolean = name == purpose

    companion object {
        /** The purpose with that string, if there is one. */
        @JvmStatic
        fun parse(purpose: String?): PromptPurpose? {
            if (purpose != null) for (p in entries) if (p.name == purpose) return p
            return null
        }
    }
}
