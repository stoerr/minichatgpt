package net.stoerr.minichatgpt.model;

import java.io.Serializable;
import java.util.Objects;

/**
 * Composite primary key for an agent, scoped to a project.
 */
public class AgentEntityId implements Serializable {

    private String projectId;
    private String id;

    public AgentEntityId() {
    }

    public AgentEntityId(String projectId, String id) {
        this.projectId = projectId;
        this.id = id;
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

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AgentEntityId that)) return false;
        return Objects.equals(projectId, that.projectId) && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(projectId, id);
    }
}
