package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.domain.change.BranchProtection;
import io.github.egeozdemirr.corebank.itgc.domain.change.BranchRule;
import io.github.egeozdemirr.corebank.itgc.infrastructure.github.GitHubAnswers.Rule;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.core.ParameterizedTypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/** The rules GitHub applies to a branch, from whichever active ruleset they come. */
class GitHubBranchRules {

    private static final ParameterizedTypeReference<List<Rule>> RULES = new ParameterizedTypeReference<>() {
    };
    private static final String REQUIRED_CHECKS = "required_status_checks";
    private static final String CHECK_NAME = "context";

    private final GitHubReader github;

    GitHubBranchRules(GitHubReader github) {
        this.github = github;
    }

    BranchProtection of(String branch) {
        List<Rule> rules = github.pages(RULES, "/rules/branches/{branch}", branch).stream().flatMap(List::stream)
                .toList();
        return new BranchProtection(rules.stream().map(GitHubBranchRules::toDomain).toList(),
                rules.stream().flatMap(rule -> settingsOf(rule).getOrDefault(REQUIRED_CHECKS, missing()).valueStream())
                        .map(check -> check.path(CHECK_NAME).asString()).collect(Collectors.toSet()));
    }

    private static BranchRule toDomain(Rule rule) {
        return new BranchRule(rule.type(), settingsOf(rule).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, setting -> setting.getValue().toString())));
    }

    private static Map<String, JsonNode> settingsOf(Rule rule) {
        return rule.parameters() == null ? Map.of() : rule.parameters();
    }

    private static JsonNode missing() {
        return MissingNode.getInstance();
    }
}
