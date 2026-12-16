package com.smarthiring.scoring;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TfIdfCosineSimilarityTests {

    private final TfIdfCosineSimilarity similarity = new TfIdfCosineSimilarity();

    @Test
    void identicalAndDisjointTextsProduceOneAndZero() {
        String text = "Build high throughput Kafka and Redis backend pipelines in Python";
        assertThat(similarity.score(text, text)).isCloseTo(1.0, within(1e-9));
        assertThat(similarity.score(text, "Pastry chef baking croissants in Paris")).isEqualTo(0.0);
        assertThat(similarity.score("", text)).isEqualTo(0.0);
        assertThat(similarity.score(text, null)).isEqualTo(0.0);
    }

    @Test
    void strongerTechnicalOverlapScoresHigherThanWeakOverlap() {
        String jobDoc = TfIdfCosineSimilarity.buildJobDocument(
                "Senior backend engineer building distributed event pipelines",
                List.of(new RequiredSkill("python", 5, true), new RequiredSkill("kafka", 3, false)),
                List.of("kubernetes", "redis")
        );
        String strongCv = "Backend engineer with 6 years building distributed Kafka and Redis pipelines using Python and k8s";
        String weakCv = "Frontend designer working on marketing brochures and Figma layouts with basic Python";

        double strongScore = similarity.score(jobDoc, strongCv);
        double weakScore = similarity.score(jobDoc, weakCv);

        assertThat(strongScore).isGreaterThan(weakScore);
        assertThat(strongScore).isBetween(0.0, 1.0);
        assertThat(weakScore).isBetween(0.0, 1.0);
    }

    @Test
    void corpusIdfWeightsRareDomainTermsHigherThanCommonTerms() {
        Map<String, Integer> corpusDf = Map.of(
                "engineer", 950,
                "kafka", 10,
                "redis", 15
        );
        String job = "engineer kafka redis";
        double rareMatch = similarity.score(job, "kafka redis", corpusDf, 1000);
        double commonMatch = similarity.score(job, "engineer", corpusDf, 1000);

        assertThat(rareMatch).isGreaterThan(commonMatch);
    }
}
