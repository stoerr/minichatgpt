CREATE TABLE agents (
    id VARCHAR(255) PRIMARY KEY,
    icon VARCHAR(10) NOT NULL,
    name VARCHAR(255) NOT NULL,
    system_prompt TEXT NOT NULL
);
