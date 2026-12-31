package com.schemasentry.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "analysis_findings")
public class AnalysisFindingEntity {

    @Id
    private UUID id;

    @Column(name = "job_id", nullable = false)
    private UUID jobId;

    @Column(name = "rule_code", nullable = false, length = 64)
    private String ruleCode;

    @Column(nullable = false, length = 32)
    private String category;

    @Column(nullable = false, length = 16)
    private String severity;

    @Column(nullable = false, length = 16)
    private String source;

    @Column(name = "line_start")
    private Integer lineStart;

    @Column(name = "line_end")
    private Integer lineEnd;

    @Column(name = "affected_object", length = 255)
    private String affectedObject;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Column(name = "evidence_sql", columnDefinition = "text")
    private String evidenceSql;

    @Column(columnDefinition = "text")
    private String mitigation;

    @Column(name = "score_impact", nullable = false)
    private int scoreImpact;

    public AnalysisFindingEntity() {}

    public AnalysisFindingEntity(UUID id, UUID jobId, String ruleCode, String category, String severity,
                                 String source, Integer lineStart, Integer lineEnd, String affectedObject,
                                 String title, String description, String evidenceSql, String mitigation,
                                 int scoreImpact) {
        this.id = id;
        this.jobId = jobId;
        this.ruleCode = ruleCode;
        this.category = category;
        this.severity = severity;
        this.source = source;
        this.lineStart = lineStart;
        this.lineEnd = lineEnd;
        this.affectedObject = affectedObject;
        this.title = title;
        this.description = description;
        this.evidenceSql = evidenceSql;
        this.mitigation = mitigation;
        this.scoreImpact = scoreImpact;
    }

    public UUID getId() { return id; }
    public UUID getJobId() { return jobId; }
    public String getRuleCode() { return ruleCode; }
    public String getCategory() { return category; }
    public String getSeverity() { return severity; }
    public String getSource() { return source; }
    public Integer getLineStart() { return lineStart; }
    public Integer getLineEnd() { return lineEnd; }
    public String getAffectedObject() { return affectedObject; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getEvidenceSql() { return evidenceSql; }
    public String getMitigation() { return mitigation; }
    public int getScoreImpact() { return scoreImpact; }
}
