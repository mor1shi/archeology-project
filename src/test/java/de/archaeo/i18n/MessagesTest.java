package de.archaeo.i18n;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessagesTest {
    @Test
    void formatsPlaceholdersAndSwitchesLanguage() {
        Messages messages = new Messages("ru");
        assertThat(messages.format("login.version", "0.1.0")).isEqualTo("Версия 0.1.0");
        assertThat(messages.format("main.welcome", "Анна")).contains("Анна");
        assertThat(messages.isRussian()).isTrue();

        assertThat(messages.get("main.nav.monuments")).doesNotContain("Ð", "Ñ");
        messages.setLanguage("en");
        assertThat(messages.isRussian()).isFalse();
        assertThat(messages.format("login.version", "0.1.0")).isEqualTo("Version 0.1.0");
        assertThat(messages.get("main.nav.monuments")).isEqualTo("Monuments");
        assertThat(messages.get("main.nav.monuments")).doesNotContain("Ð", "Ñ");
    }
}
