# Text-to-SQL Chat Assistant

A Java Swing desktop app that uses an LLM through OpenRouter to convert natural-language questions into MySQL `SELECT` queries, execute them with JDBC, and summarize the returned data in plain English.

> **Project summary:** A Java desktop assistant that uses an LLM to translate natural-language questions into MySQL queries and explain the results in plain English.

## Demo

Tested with the sample data described below:

| Example question | Result |
|---|---|
| Which students are majoring in Computer Science? | Asha and Neha |
| What is the average score for each course? | Databases: 91.5; Statistics: 92.0 |
| List the students and their scores in Databases. | Asha: 88; Neha: 95 |
| How many students are in each major? | Computer Science: 2; Mathematics: 1 |
| How are you? | The app says it can answer questions about students, courses, and grades |

These example answers depend on the database contents and the model response.

## How it works

1. The user enters a question in the Swing chat window.
2. The app sends the question and a database schema description to the configured OpenRouter model.
3. The model returns a read-only SQL query or the `NOT_A_DATABASE_QUESTION` marker for unrelated questions.
4. The app applies basic SQL checks, runs accepted queries against MySQL through JDBC, and limits returned rows.
5. The app sends the result data to the model for a concise natural-language answer.

## Technology

- Java 11+ (tested with a newer JDK)
- Swing and `SwingWorker`
- Maven
- MySQL Connector/J and JDBC
- Gson
- dotenv-java
- OpenRouter Chat Completions API

## Requirements

- JDK 11 or later
- Maven
- MySQL Server
- An OpenRouter API key and a model identifier available to your account

## Database setup

The app expects a database called `Students` with the following tables and columns:

```sql
CREATE DATABASE IF NOT EXISTS Students;
USE Students;

CREATE TABLE students (
    id INT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    major VARCHAR(100)
);

CREATE TABLE courses (
    course_id INT PRIMARY KEY AUTO_INCREMENT,
    course_name VARCHAR(150) NOT NULL,
    department VARCHAR(100)
);

CREATE TABLE grades (
    grade_id INT PRIMARY KEY AUTO_INCREMENT,
    student_id INT NOT NULL,
    course_id INT NOT NULL,
    score DECIMAL(5,2),
    FOREIGN KEY (student_id) REFERENCES students(id),
    FOREIGN KEY (course_id) REFERENCES courses(course_id)
);
```

Optional sample rows for trying the example questions:

```sql
INSERT INTO students (name, major) VALUES
('Asha', 'Computer Science'),
('Ravi', 'Mathematics'),
('Neha', 'Computer Science');

INSERT INTO courses (course_name, department) VALUES
('Databases', 'Computer Science'),
('Statistics', 'Mathematics');

INSERT INTO grades (student_id, course_id, score) VALUES
(1, 1, 88),
(2, 2, 92),
(3, 1, 95);
```

If you have already inserted sample data, do not insert it again unless you want duplicates. Keep the schema in the prompt in `TextToSqlBot.java` consistent with your actual database.

## Configuration

Copy `.env.example` to `.env` in the project root (the same folder as `pom.xml`) and set your local values:

```dotenv
DB_URL=jdbc:mysql://localhost:3306/Students
DB_USER=your_mysql_username
DB_PASS=your_mysql_password
OPENROUTER_API_KEY=your_openrouter_api_key
OPENROUTER_MODEL=openai/gpt-oss-120b
```

The application checks operating-system environment variables first, then loads `.env`. `DB_PASS` may be empty only if your MySQL account has no password. Verify that the chosen model identifier is available to your OpenRouter account.

**Never commit `.env`, API keys, passwords, or private database data.** Commit `.env.example` with placeholders only. If a real key was committed at any time, revoke it and create a new one; removing it from the latest commit does not remove it from Git history.

## Build and run

From the project root (where `pom.xml` is located):

```powershell
mvn clean package
mvn exec:java
```

The Maven exec plugin launches `TextToSqlBot`. The package build also creates an assembly JAR in `target/`.

## Safety and limitations

This is an educational prototype, **not a production-ready database agent**. The SQL checks are basic text checks, not a full SQL parser or a complete security boundary. A model can return unexpected SQL, and prompts alone do not make generated SQL safe.

- Use a dedicated MySQL account with `SELECT` permission only, restricted to this demo database/tables.
- Do not connect the app to sensitive or important data, and do not send confidential data to an external model without authorization.
- Keep query timeouts and row limits enabled; consider stronger SQL parsing/validation and a least-privilege database setup before further use.
- Do not log credentials.
- The project currently has no automated tests or measured SQL-generation evaluation benchmark.

## GitHub checklist

Before pushing, check that local secrets are not staged:

```powershell
git status --short
git check-ignore -v .env
git diff --cached
```

The `.gitignore` should ignore `.env`, `.idea/`, and `target/`, while allowing `.env.example` to be committed.

## License

No license is included. Add a license if you want to grant others permission to reuse or modify the project.
