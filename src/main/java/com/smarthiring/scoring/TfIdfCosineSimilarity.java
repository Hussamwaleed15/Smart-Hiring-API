package com.smarthiring.scoring;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class TfIdfCosineSimilarity {

    public double score(String jobText, String cvText) {
        List<String> jobTokens = TextTokenizer.tokenize(jobText);
        List<String> cvTokens = TextTokenizer.tokenize(cvText);
        if (jobTokens.isEmpty() || cvTokens.isEmpty()) {
            return 0.0;
        }
        Map<String, Integer> df = new HashMap<>();
        for (String term : new HashSet<>(jobTokens)) {
            df.merge(term, 1, Integer::sum);
        }
        for (String term : new HashSet<>(cvTokens)) {
            df.merge(term, 1, Integer::sum);
        }
        return computeCosine(jobTokens, cvTokens, df, 2);
    }

    public double score(
            String jobText,
            String cvText,
            Map<String, Integer> corpusDocumentFrequencies,
            int totalCorpusDocuments
    ) {
        List<String> jobTokens = TextTokenizer.tokenize(jobText);
        List<String> cvTokens = TextTokenizer.tokenize(cvText);
        if (jobTokens.isEmpty() || cvTokens.isEmpty()) {
            return 0.0;
        }
        int effectiveDocs = Math.max(2, totalCorpusDocuments);
        Map<String, Integer> df = corpusDocumentFrequencies == null ? Map.of() : corpusDocumentFrequencies;
        return computeCosine(jobTokens, cvTokens, df, effectiveDocs);
    }

    public static String buildJobDocument(
            String description,
            Collection<RequiredSkill> requiredSkills,
            Collection<String> niceToHaveSkills
    ) {
        StringBuilder sb = new StringBuilder();
        if (description != null && !description.isBlank()) {
            sb.append(description.trim());
        }
        if (requiredSkills != null) {
            for (RequiredSkill skill : requiredSkills) {
                if (skill != null) {
                    sb.append(' ').append(skill.name());
                }
            }
        }
        if (niceToHaveSkills != null) {
            for (String skill : niceToHaveSkills) {
                String normalized = SkillNormalizer.normalize(skill);
                if (!normalized.isEmpty()) {
                    sb.append(' ').append(normalized);
                }
            }
        }
        return sb.toString().trim();
    }

    private double computeCosine(
            List<String> docA,
            List<String> docB,
            Map<String, Integer> docFreq,
            int totalDocs
    ) {
        Map<String, Double> vecA = tfidfVector(docA, docFreq, totalDocs);
        Map<String, Double> vecB = tfidfVector(docB, docFreq, totalDocs);

        double dot = 0.0;
        double normA = 0.0;
        double normB = 0.0;

        for (Map.Entry<String, Double> entry : vecA.entrySet()) {
            double valA = entry.getValue();
            normA += valA * valA;
            Double valB = vecB.get(entry.getKey());
            if (valB != null) {
                dot += valA * valB;
            }
        }
        for (double valB : vecB.values()) {
            normB += valB * valB;
        }
        if (normA <= 0.0 || normB <= 0.0) {
            return 0.0;
        }
        double cosine = dot / (Math.sqrt(normA) * Math.sqrt(normB));
        return Math.max(0.0, Math.min(1.0, cosine));
    }

    private Map<String, Double> tfidfVector(
            List<String> tokens,
            Map<String, Integer> docFreq,
            int totalDocs
    ) {
        Map<String, Integer> counts = new HashMap<>();
        for (String token : tokens) {
            counts.merge(token, 1, Integer::sum);
        }
        double length = tokens.size();
        Map<String, Double> vector = new HashMap<>(counts.size());
        Set<String> terms = counts.keySet();
        for (String term : terms) {
            double tf = counts.get(term) / length;
            int df = Math.max(0, docFreq.getOrDefault(term, 1));
            double idf = Math.log((totalDocs + 1.0) / (df + 1.0)) + 1.0;
            vector.put(term, tf * idf);
        }
        return vector;
    }
}
