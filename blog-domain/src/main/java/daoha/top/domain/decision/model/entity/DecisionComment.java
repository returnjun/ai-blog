package daoha.top.domain.decision.model.entity;

import daoha.top.domain.decision.model.valobj.DecisionAuthor;
import java.time.Instant;

public record DecisionComment(long id, long decisionId, DecisionAuthor author, String body, Instant createdAt) {}
