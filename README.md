# GitCon

[![CI](https://github.com/RinzlerN26/Gitcon/actions/workflows/ci.yml/badge.svg)](https://github.com/RinzlerN26/Gitcon/actions/workflows/ci.yml)

GitCon is a full-stack GitHub integration and security analysis platform built with **Spring Boot** and **React + TypeScript**.

It provides REST APIs and a web dashboard for interacting with GitHub resources such as repositories, issues, commits, and pull requests. It also detects hardcoded secrets in commits with AI-powered analysis, and finds known vulnerabilities in npm and Maven dependencies.

---

## Architecture

GitCon consists of two applications:

- **GitCon Backend** — Spring Boot REST API
- **GitCon UI** — React + TypeScript web dashboard

The application uses:

- PostgreSQL for persistence
- Nginx as a reverse proxy in Docker environments
- pgAdmin for database administration
- GitHub API for GitHub integration
- Gemini API for AI-powered security analysis
- OSV.dev and Maven Central for dependency scanning

---

## Project Structure

```text
GitCon/
│
├── Gitcon/                         # Spring Boot backend
│   ├── src/
│   ├── Dockerfile
│   ├── docker-compose.local.yml
│   ├── docker-compose.yml
│   ├── docker-compose.prod.yml
│   ├── nginx/
│   │   ├── nginx.dev.conf
│   │   └── nginx.prod.conf
│   ├── .env
│   └── README.md
│
└── Gitcon-UI/                      # React frontend
    ├── src/
    ├── public/
    ├── Dockerfile
    ├── Dockerfile.dev
    ├── package.json
    ├── vite.config.ts
    └── README.md
```

---

# Features

## GitHub Integration

- Fetch repositories
- Create issues
- Retrieve issues
- Get commit history
- Create pull requests
- Manage GitHub credentials

## Security

- Hybrid commit scanning: known secret formats are detected locally, everything else is analyzed with Gemini
- Private keys, GitHub, AWS access key, Google, Slack and Stripe tokens, and connection strings with passwords are redacted before the code is sent to Gemini
- Secrets without a known format, such as plain passwords, are still sent to Gemini because only the AI can recognize them
- Secret values are masked before findings are saved or returned; if a value cannot be masked reliably, the code line is hidden
- Findings point to the real line number in the file
- Files that could not be scanned are listed, and the scan is marked incomplete
- A failed or timed out AI or GitHub call fails the scan, it is never reported as clean
- Dependency scanning: npm and Maven libraries are checked against the OSV.dev vulnerability database, with severity, CVE and the version to upgrade to
- Maven versions are resolved from properties, parent POMs and BOMs without running the project's build
- npm scans include transitive libraries, Maven scans check direct dependencies only and are marked incomplete
- GitHub tokens are encrypted at rest with AES-GCM

## Web Dashboard

The GitCon UI provides a web interface for:

- GitHub repository interaction
- Issue management
- Commit browsing
- Security scanning and scan history
- GitHub credential management

---

# Tech Stack

## Backend

- Java 21
- Spring Boot
- Spring Security
- Maven
- PostgreSQL
- JWT
- REST APIs

## Frontend

- React
- TypeScript
- Vite
- Redux Toolkit
- RTK Query
- React Router
- Chakra UI
- Axios
- React Icons

## Infrastructure

- Docker
- Docker Compose
- Nginx
- PostgreSQL
- pgAdmin

## External Services

- GitHub API
- Gemini API
- OSV.dev API
- Maven Central

---

# Environment Configuration

Create a `.env` file inside the `Gitcon` backend directory.

```env
DB_HOST=localhost
DB_PORT=5432
DB_NAME=gitcon
DB_USERNAME=gitcon
DB_PASSWORD=gitcon_password

GITHUB_TOKEN=your_github_token_here
GEMINI_API_KEY=your_gemini_api_key_here

JWT_SECRET=your_jwt_secret_here
GITHUB_ENCRYPTION_KEY=your_github_encryption_key_here

PGADMIN_DEFAULT_EMAIL=admin@gitcon.com
PGADMIN_DEFAULT_PASSWORD=admin
```

`JWT_SECRET` needs at least 32 characters, and `GITHUB_ENCRYPTION_KEY` must be exactly 64 hexadecimal characters. Generate a separate value for each with:

```bash
openssl rand -hex 32
```

For Docker environments, the backend connects to PostgreSQL using the Docker service name:

```env
DB_HOST=db-server
DB_PORT=5432
```

> Do not commit `.env` to source control.

---

# Running GitCon

GitCon supports three configurations:

| Configuration | Backend | Frontend     | PostgreSQL | pgAdmin | Nginx    |
| ------------- | ------- | ------------ | ---------- | ------- | -------- |
| Local         | Host    | Host         | Docker     | Docker  | Not used |
| Docker Dev    | Docker  | Docker/Vite  | Docker     | Docker  | Docker   |
| Docker Prod   | Docker  | Docker Build | Docker     | Docker  | Docker   |

---

# 1. Local Development

In the local configuration, only the database infrastructure runs inside Docker.

```text
React/Vite        → Host
Spring Boot       → Host
PostgreSQL        → Docker
pgAdmin           → Docker
Nginx             → Not used
```

## Start PostgreSQL and pgAdmin

From the `Gitcon` backend directory:

```bash
docker compose -f docker-compose.local.yml up -d
```

This starts:

- PostgreSQL
- pgAdmin

### PostgreSQL

```text
Host: localhost
Port: 5432
Database: gitcon
```

### pgAdmin

Open:

```text
http://localhost:5050
```

Default credentials:

```text
Email: admin@gitcon.com
Password: admin
```

---

## Start the Backend

For local execution, configure:

```env
DB_HOST=localhost
DB_PORT=5432
```

Spring Boot does not read `.env` by itself. Load it into the terminal first, from the `Gitcon` directory.

macOS/Linux:

```bash
set -a; . ./.env; set +a
```

Windows PowerShell:

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s][^=]*=' } | ForEach-Object {
  $k, $v = $_ -split '=', 2
  Set-Item "env:$($k.Trim())" $v.Trim()
}
```

Then run in the same terminal:

### macOS/Linux

```bash
./mvnw spring-boot:run
```

### Windows PowerShell

```powershell
.\mvnw spring-boot:run
```

The backend runs at:

```text
http://localhost:8080
```

---

## Start the Frontend

Navigate to:

```text
Gitcon-UI/
```

Install dependencies:

```bash
npm install
```

Start Vite:

```bash
npm run dev
```

The UI runs at:

```text
http://localhost:5173
```

The Vite development proxy forwards:

```text
/api/*
```

to:

```text
http://localhost:8080
```

---

## Local Architecture

```text
                  Browser
                     │
                     ▼
              ┌─────────────┐
              │ Vite :5173  │
              └──────┬──────┘
                     │
                  /api/*
                     │
                     ▼
              ┌─────────────┐
              │Spring :8080 │
              └──────┬──────┘
                     │
                     ▼
             ┌──────────────┐
             │ PostgreSQL   │
             │    :5432     │
             └──────────────┘
                     ▲
                     │
             ┌──────────────┐
             │   pgAdmin    │
             │    :5050     │
             └──────────────┘
```

---

# 2. Docker Development

Docker development runs the complete application inside Docker.

```text
Spring Boot → Docker
React/Vite  → Docker
PostgreSQL  → Docker
pgAdmin     → Docker
Nginx       → Docker
```

Start the environment from the `Gitcon` directory:

```bash
docker compose up --build
```

The application is available at:

```text
http://localhost
```

pgAdmin is available at:

```text
http://localhost:5050
```

---

## Docker Development Architecture

```text
                         Browser
                            │
                            ▼
                     ┌─────────────┐
                     │ Nginx :80   │
                     └──────┬──────┘
                            │
                 ┌──────────┴──────────┐
                 │                     │
                 ▼                     ▼
           Vite UI :5173          Spring :8080
                 │                     │
                 │ /api                │
                 └─────────────────────┘
                                       │
                                       ▼
                                PostgreSQL :5432
                                       ▲
                                       │
                                  pgAdmin :5050
```

### Development UI

The UI runs using the Vite development server.

Docker provides:

```env
VITE_API_PROXY_TARGET=http://spring-server:8080
CHOKIDAR_USEPOLLING=true
```

Vite proxies:

```text
/api/*
```

to:

```text
http://spring-server:8080
```

---

# 3. Docker Production

Production runs the complete application inside Docker using built artifacts.

```text
React → Production Build
Spring Boot → Executable JAR
PostgreSQL → Docker
pgAdmin → Docker
Nginx → Docker
```

Start production:

```bash
docker compose -f docker-compose.prod.yml up --build -d
```

Application:

```text
http://localhost
```

pgAdmin:

```text
http://localhost:5050
```

---

## Production Architecture

```text
                         Browser
                            │
                            ▼
                     ┌─────────────┐
                     │ Nginx :80   │
                     └──────┬──────┘
                            │
                 ┌──────────┴──────────┐
                 │                     │
                 ▼                     ▼
           React static files       /api/*
                                       │
                                       ▼
                                Spring :8080
                                       │
                                       ▼
                                PostgreSQL
                                       ▲
                                       │
                                  pgAdmin
```

In production:

- React is built using Vite
- The generated `dist` directory contains the frontend assets
- Nginx serves the React static files
- Nginx forwards `/api` requests to Spring Boot
- Vite's development server is not used

---

# Nginx Routing

Nginx is used only in the Docker Development and Docker Production configurations.

## Docker Development

```text
/       → Vite :5173
/api/*  → Spring Boot :8080
```

## Docker Production

```text
/       → React static files
/api/*  → Spring Boot :8080
```

The frontend therefore communicates with the backend using:

```text
/api
```

without hardcoding the backend host or port.

---

# Frontend API Configuration

The React application uses:

```env
VITE_API_BASE_URL=/api
```

API requests look like:

```text
/api/github/repos
/api/github/issues
/api/github/{owner}/{repo}/issues
/api/github/{owner}/{repo}/commits
/api/security/scans
/api/security/scans/{scanId}
```

Routing is handled by:

- Vite proxy during development
- Nginx during production

---

# API Endpoints

## Get Repositories

```http
GET /api/github/repos
```

Fetch repositories for the configured GitHub account.

---

## Create Issue

```http
POST /api/github/issues
```

Example:

```json
{
  "owner": "RinzlerN26",
  "repo": "GitCon",
  "title": "Test Issue From GitCon",
  "body": "This issue was created via Spring Boot API"
}
```

---

## Get Issues

```http
GET /api/github/{owner}/{repo}/issues
```

Example:

```http
GET /api/github/RinzlerN26/GitCon/issues
```

---

## Get Commits

```http
GET /api/github/{owner}/{repo}/commits
```

Example:

```http
GET /api/github/RinzlerN26/GitCon/commits
```

---

## Start a Security Scan

```http
POST /api/security/scans
```

Example:

```json
{
  "owner": "octocat",
  "repository": "Hello-World",
  "commitHash": "e4fa4ae5dd1d709ce4168397bd1d200fec1b2494",
  "scanType": "SECRETS"
}
```

Use `SECRETS` to check the files changed in the commit, or `DEPENDENCIES` to check the npm and Maven libraries of the whole project at that commit.

The scan runs in the background. The endpoint returns `202 Accepted` with a scan ID, or `503` when too many scans are already waiting.

## Get Scan Progress and Result

```http
GET /api/security/scans/{scanId}
```

Returns the status (`RUNNING`, `COMPLETED` or `FAILED`), the number of scanned files, and the findings once the scan is complete.

---

## Create Pull Request

```http
POST /api/github/{owner}/{repo}/pulls
```

Example:

```json
{
  "title": "My First PR",
  "head": "feature_branch",
  "base": "main",
  "body": "This is a test pull request"
}
```

---

# Database

GitCon uses PostgreSQL.

Database configuration is provided through environment variables:

```env
DB_NAME=gitcon
DB_USERNAME=gitcon
DB_PASSWORD=gitcon_password
```

PostgreSQL data is persisted using the Docker volume:

```text
postgres_data
```

The volume is mounted at:

```text
/var/lib/postgresql
```

## Migrations

Flyway creates and updates the schema when the backend starts. The migrations are in:

```text
src/main/resources/db/migration
```

To change the schema, add a new file such as `V6__add_example_column.sql`. Never edit a migration that has already run, because the backend will refuse to start.

---

# pgAdmin

pgAdmin is available in all three configurations.

```text
http://localhost:5050
```

Default credentials:

```text
Email: admin@gitcon.com
Password: admin
```

---

# Authentication

GitCon uses JWT-based authentication.

The frontend stores the authentication token using:

```text
gitcon_token
```

RTK Query automatically adds the token to API requests:

```http
Authorization: Bearer <token>
```

---

# Security Configuration

The following values must be kept private:

```env
GITHUB_TOKEN=...
GEMINI_API_KEY=...
JWT_SECRET=...
GITHUB_ENCRYPTION_KEY=...
DB_PASSWORD=...
```

These values should only exist in the backend environment configuration.

Do not expose them through frontend `VITE_*` variables.

---

# API Testing

The backend APIs can be tested using:

- Postman
- cURL
- Swagger/OpenAPI
- GitCon UI

---

# Tests

Docker must be running. No `.env` file or API keys are needed.

```bash
./mvnw verify
```

- Unit tests cover diff parsing, secret detection, GitHub pagination and request validation.
- Integration tests run the whole application against a temporary PostgreSQL container, a fake GitHub server and a mocked Gemini client.
- Migration tests check both an empty database and one created before Flyway.

GitHub Actions runs the same command on every push to `main` and on every pull request.

---

# GitCon UI

[![CI](https://github.com/RinzlerN26/Gitcon-UI/actions/workflows/ci.yml/badge.svg)](https://github.com/RinzlerN26/Gitcon-UI/actions/workflows/ci.yml)

The frontend is maintained as a separate project:

```text
Gitcon-UI/
```

For frontend-specific setup, development, Docker, and build instructions, see:

```text
Gitcon-UI/README.md
```

---

# Useful Docker Commands

## Local

Start infrastructure:

```bash
docker compose -f docker-compose.local.yml up -d
```

Stop infrastructure:

```bash
docker compose -f docker-compose.local.yml down
```

---

## Development

Start:

```bash
docker compose up --build
```

Stop:

```bash
docker compose down
```

---

## Production

Start:

```bash
docker compose -f docker-compose.prod.yml up --build -d
```

Stop:

```bash
docker compose -f docker-compose.prod.yml down
```

View logs:

```bash
docker compose -f docker-compose.prod.yml logs -f
```
