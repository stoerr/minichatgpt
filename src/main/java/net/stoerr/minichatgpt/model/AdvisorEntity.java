package net.stoerr.minichatgpt.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

@Entity
@Table(name = "advisors")
@IdClass(AdvisorEntityId.class)
public class AdvisorEntity {

    @Id
    @Column(name = "project_id", nullable = false)
    private String projectId;

    @Id
    private String id;

    @Column(nullable = false)
    private String icon;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String systemPrompt;

    @Column(nullable = false)
    private boolean enabled;

    public AdvisorEntity() {
    }

    public AdvisorEntity(String projectId, String id, String icon, String name, String systemPrompt) {
        this.projectId = projectId;
        this.id = id;
        this.icon = icon;
        this.name = name;
        this.systemPrompt = systemPrompt;
        this.enabled = false;
    }

    public String getProjectId() {
        return projectId;
    }

    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getIcon() {
        return icon;
    }

    public void setIcon(String icon) {
        this.icon = icon;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public void setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
