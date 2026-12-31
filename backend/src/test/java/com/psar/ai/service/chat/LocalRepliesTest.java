package com.psar.ai.service.chat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocalRepliesTest {
    @Test void standaloneSocialTurnsAreLocalizedWithoutModelInference() {
        for (String input : List.of("Hi", " HELLO! ", "hey...", "សួស្ដី។", "សួស្តី", "ជំរាបសួរ")) {
            assertThat(LocalReplies.answer(input, "en")).isEqualTo("Hello! How can I help?");
            assertThat(LocalReplies.answer(input, "km")).startsWith("សួស្តី!");
        }
        for (String input : List.of("Thanks", "Thank you.", "thank you very much", "អរគុណ។", "អរគុណច្រើន")) {
            assertThat(LocalReplies.answer(input, "en")).isEqualTo("You're welcome!");
            assertThat(LocalReplies.answer(input, "km")).isEqualTo("មិនអីទេ!");
        }
        for (String input : List.of("ok", "Okay!", "got it", "understood", "យល់ហើយ", "បានហើយ។")) {
            assertThat(LocalReplies.answer(input, "en")).isEqualTo("I've received your message.");
            assertThat(LocalReplies.answer(input, "km")).isEqualTo("ខ្ញុំបានទទួលសាររបស់អ្នក។");
        }
    }

    @Test void neverConsumesMixedRequestsQuestionsOrActionConfirmation() {
        for (String input : List.of("hello, can I return this?", "Hello! Find products rice", "Thanks\nshow orders",
                "thank you and cancel my order", "hello?", "Ok, confirm the proposal", "yes", "sure", "",
                "សួស្តី តើខ្ញុំអាចប្តូរទំនិញបានទេ?", "អរគុណ។ បង្ហាញការបញ្ជាទិញ")) {
            assertThat(LocalReplies.answer(input, "en")).as(input).isNull();
            assertThat(LocalReplies.answer(input, "km")).as(input).isNull();
        }
    }

    @Test void outputClassificationIsConservative() {
        assertThat(OutputBudget.classify("What does refurbished mean?")).isEqualTo(OutputBudget.Kind.SIMPLE);
        assertThat(OutputBudget.classify("តើទំនិញកែលម្អឡើងវិញមានន័យដូចម្តេច?")).isEqualTo(OutputBudget.Kind.SIMPLE);
        assertThat(OutputBudget.classify("compare two laptops")).isEqualTo(OutputBudget.Kind.COMPARISON);
        assertThat(OutputBudget.classify("ប្រៀបធៀបកុំព្យូទ័រយួរដៃពីរគ្រឿង")).isEqualTo(OutputBudget.Kind.COMPARISON);
        for (String input : List.of("compare two laptops in detail", "compare and explain every reason", "what does this mean? Explain each step",
                "How can I optimize a large codebase?", "what does refurbished mean? and how does warranty work?"))
            assertThat(OutputBudget.classify(input)).as(input).isEqualTo(OutputBudget.Kind.COMPLEX);
    }
}
