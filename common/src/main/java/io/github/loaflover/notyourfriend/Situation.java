package io.github.loaflover.notyourfriend;

/** What was going on when a player did or said something. */
enum Situation {
    MEET("meeting someone"), TOGETHER("being with someone"), WORK("digging and building"), MONSTER("seeing a monster"), HURT("getting hurt"),
    REPLY("answering"), ANY("other");

    final String label;

    Situation(String label) {
        this.label = label;
    }
}
