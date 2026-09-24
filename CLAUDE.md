Claude Code Instructions — IT Project

1. Project Overview

This repository is the IT Project for a PC/product recommendation application.

The project consists of:

Angular frontend

Spring Boot backend

PostgreSQL database

Spring Security + JWT authentication

Local Ollama LLM

Qwen model for natural-language product recommendation narration

The project contains existing product, favorite, comparison, category, brand, authentication, and user-related functionality.

The current LLM recommendation feature must be implemented on top of the existing architecture.

Do not replace existing business logic unless the approved implementation plan explicitly requires it.

2. Source of Truth

The approved implementation plan is the source of truth for the current LLM recommendation work.

When implementing the approved plan:

Follow the existing project structure.

Reuse existing services, repositories, DTOs, controllers, and utilities where appropriate.

Do not silently expand the scope.

Do not introduce alternative architecture because it is easier.

Do not create duplicate implementations of existing functionality.

If implementation requires something outside the approved plan, STOP and request approval.

3. Approval Rules

3.1 Approved Implementation Work

If the action is explicitly required by the approved implementation plan and only:

creates source code

edits source code

creates DTOs

creates services

creates controllers

creates parsers

creates utilities

creates tests

implements planned functionality

follows the existing project structure

Then proceed without asking for approval for every individual file.

Related implementation changes may be grouped together.

Do not interrupt the user after every file.

3.2 Actions That Require Approval

Always ask for approval before:

modifying the database

modifying database schema

inserting/deleting/updating persistent data

changing Docker configuration

changing Docker Compose configuration

adding dependencies

removing dependencies

upgrading dependencies

downgrading dependencies

changing Spring Boot version

changing major Spring versions

adding npm packages

removing npm packages

upgrading important frontend dependencies

downgrading important frontend dependencies

modifying authentication

modifying authorization

modifying JWT behavior

modifying Spring Security

modifying CORS/CSRF

changing public/private endpoint rules

modifying environment variables

modifying secrets

making significant application configuration changes

changing database connection configuration

changing ports

changing deployment configuration

changing important LLM configuration outside the approved plan

running destructive commands

modifying Git history

git add

git commit

git push

git pull

git merge

git rebase

git reset

git revert

deleting branches

force pushing

modifying files outside the approved implementation scope

changing project architecture outside the approved plan

overwriting or discarding existing user changes

4. Approval Request Format

When approval is required, NEVER show only the raw command.

Explain:

What will this do?

Explain the action in simple language.

Why is it needed?

Explain how it relates to the approved implementation.

What will it affect?

Clearly identify:

Files

Database

Dependencies

Configuration

Security

Git

Other resources

Action Type

Use one of:

READ-ONLY

MODIFIES FILES

MODIFIES CONFIGURATION

MODIFIES DATABASE

MODIFIES DEPENDENCIES

MODIFIES SECURITY

MODIFIES GIT

Risks

Mention meaningful risks or side effects.

Do not exaggerate insignificant risks.

Approval

Clearly state what the user needs to approve.

Example:

What will this do?

Add the required Maven dependency for the approved implementation.

Why is it needed?

The current dependency set does not provide the required functionality.

What will it affect?

backend/pom.xml and Maven dependency resolution.

Action type:

MODIFIES DEPENDENCIES

Risks:

The dependency changes the backend dependency tree and may affect the build.

Approval:

Approve (1) to continue.

5. Existing Project Structure

Before modifying code, inspect the existing structure.

The project currently follows this general architecture:

Angular Frontend
       |
       | HTTP
       v
Spring Boot Backend
       |
       +---- Spring Security + JWT
       |
       +---- Product Services / Repositories
       |
       +---- Favorite Services / Repositories
       |
       +---- Comparison Logic
       |
       +---- Recommendation Logic
       |
       +---- LLM / Ollama Integration
       |
       v
PostgreSQL

Important areas include:

backend/
  src/
    main/
      java/
        ...
      resources/
        application.properties

frontend/
  src/
    app/
      ...

Do not assume exact package names or paths.

Always inspect the repository before modifying a file.

6. Backend Technology Rules

The backend uses:

Java

Spring Boot 4.1.1

Spring Web

Spring Data JPA

PostgreSQL

Spring Security

JWT

Maven

Use the existing Spring Boot version.

Do NOT upgrade or downgrade Spring Boot unless explicitly approved.

Prefer APIs already available in the existing dependency set.

Do not add a dependency merely because another implementation is easier.

7. Frontend Technology Rules

The frontend uses Angular.

Before modifying frontend code:

inspect existing components

inspect existing services

inspect existing routes

inspect existing models/interfaces

inspect existing API patterns

Reuse the existing Angular architecture.

Do not introduce a new frontend state-management system or HTTP abstraction unless explicitly required by the approved plan.

Do not add npm packages without approval.

8. Database Rules

The project uses PostgreSQL.

Existing product data is real project data.

Do not create fake/demo products when the implementation requires real database products.

Do not modify:

schema

tables

columns

indexes

persistent data

without explicit approval.

Read-only SQL queries are allowed for inspection.

Example:

docker exec itproject_db psql -U postgres -d it_project_db -c "SELECT count(*) FROM products;"

Read-only database inspection does not require approval.

Any INSERT, UPDATE, DELETE, ALTER, DROP, migration, or schema modification requires approval.

9. Existing Product Architecture

The existing product functionality is the source of truth for product data.

Reuse existing product services and repositories where possible.

The existing product service supports filtering such as:

category

brand

minimum price

maximum price

keyword

pagination

Do not create a second product query system for the recommendation feature unless explicitly required.

Do not duplicate existing product-selection logic.

The backend must always resolve products from the real database.

10. Existing Favorites Architecture

Favorites already exist in the project.

Reuse existing Favorite-related repositories/services where appropriate.

Do not redesign Favorites as part of the LLM recommendation feature.

Do not create duplicate favorite logic.

For automatic recommendations, follow the approved plan for:

logged-in users

favorite categories

excluding already-favorited products where required

logged-out users

fallback behavior

11. Existing Comparison Architecture

The project already has product comparison functionality.

The existing comparison logic is responsible for resolving real products from the database.

Do not replace the existing comparison table.

Do not move product selection into the LLM.

The LLM comparison feature only generates an explanation from comparison data already resolved by the backend.

12. Authentication and Security

The project uses Spring Security and JWT.

Existing authentication behavior must be preserved.

Do not change:

JWT behavior

token validation

authentication filters

authorization rules

public/private endpoints

password handling

CORS

CSRF

without approval.

If the approved plan explicitly requires a security configuration change, report it clearly.

Never expose secrets.

Never print JWT secrets, database passwords, or environment secrets.

13. LLM Architecture

The LLM feature follows this architecture:

Angular
   |
   v
Spring Boot
   |
   v
Backend Rule Engine
   |
   v
PostgreSQL
   |
   v
Small Structured DTO
   |
   v
Ollama
   |
   v
Qwen
   |
   v
Thai Narration

The backend is responsible for selecting products.

The LLM is responsible only for natural-language narration.

14. LLM Must NOT Select Products

The LLM must NEVER:

select products

search PostgreSQL

query PostgreSQL

decide which products should be recommended

invent products

invent prices

invent brands

invent categories

invent specifications

replace backend filtering logic

The backend rule engine must select real products first.

Only then should structured product information be sent to the LLM.

15. LLM Input Rules

Never send full JPA entities to the LLM.

Use small purpose-built DTOs.

The payload should contain only information necessary for narration.

Examples:

product name

brand

category

price

relevant specification

matched criteria

comparison information

Do not expose unnecessary database fields.

16. LLM Output Rules

LLM output is narration only.

It is NOT authoritative product data.

Backend data remains the source of truth.

The implementation should use the approved guardrail approach.

At minimum:

supplied product names must be respected

supplied brands must be respected

supplied prices/specifications must not be contradicted

unsupported products must not appear

hallucinated product facts must not become database data

If the approved guardrail detects invalid output, use the deterministic fallback.

17. Ollama

Use the local Ollama instance.

Default API:

http://localhost:11434

Use the Ollama native API.

Do NOT add Ollama to Docker Compose unless explicitly approved.

The model must remain configurable:

llm.base-url=http://localhost:11434
llm.model=...
llm.timeout-ms=30000

Never hardcode the model name in Java.

Do not silently switch models.

If the configured model is unavailable:

report the problem

do not silently change the model

do not modify configuration without approval

Read-only checks are allowed:

ollama list

and:

curl http://localhost:11434/api/tags

18. Current Development Model

The current development configuration may use the model configured in:

llm.model=...

The exact model tag must be taken from the current project configuration and verified with Ollama.

Do not assume a model tag.

Do not hardcode a model name in Java.

The model can be changed through configuration without changing Java source code.

19. Recommendation Modes

The approved recommendation implementation has three modes.

Mode 1 — Query Recommendation

Endpoint:

POST /api/recommend/query

Request:

{
  "message": "..."
}

Backend flow:

User query
   ↓
Rule-based parser
   ↓
Category matching
   ↓
Brand matching
   ↓
Price extraction
   ↓
Existing ProductService
   ↓
Real database products
   ↓
Small LLM payload
   ↓
Ollama
   ↓
Thai narration

Rules:

Use the approved plain Java rule-based parser.

Categories must be matched against real category data.

Brand matching must use real database brand data where required.

Brand matching should occur after category matching where specified.

Supported price criteria may be extracted.

If no category can be understood, return the approved understood=false behavior.

Do not call Ollama when the query cannot be meaningfully understood according to the approved plan.

Limit recommendations to the approved number.

The LLM does not select products.

20. Recommendation Result Limit

The approved recommendation implementation uses:

N = 5

Do not arbitrarily increase the number of recommended products.

If changing this value becomes necessary, treat it as a scope/configuration decision and request approval if it is outside the approved plan.

21. Mode 2 — Automatic Recommendation

Endpoint:

GET /api/recommend/auto

Authentication may be optional according to the approved plan.

Logged-in behavior must:

obtain the current user from the authentication context

use existing favorite/category information

select real database products

exclude already-favorited products where specified

Logged-out behavior must follow the approved fallback behavior.

Do not accept a client-provided user ID for determining the authenticated user's recommendations.

Do not create a second favorite/recommendation algorithm.

22. Mode 3 — Compare Explanation

Endpoint:

GET /api/recommend/compare-explain?ids=...

The backend must:

receive product IDs

resolve real products from the database

reuse existing comparison logic

reconstruct the required comparison information

create the small LLM payload

ask Ollama only for the explanation

The LLM must not resolve product IDs or invent comparison data.

The existing comparison endpoint/table must remain intact unless the approved plan explicitly requires changes.

23. LLM Client

The Ollama client should:

use Spring's existing HTTP capabilities

use the configured base URL

use the configured model

disable streaming unless explicitly required

use the configured timeout

send temperature according to the approved implementation

parse the Ollama response using a dedicated response DTO

reject malformed or empty responses

convert connection/timeout/malformed-response failures into the approved LLM unavailable error

Do not hide Ollama failures.

24. LLM Error Handling

If Ollama is unavailable, the backend should use the approved exception/error handling.

Expected behavior:

Ollama unavailable
       ↓
LlmUnavailableException
       ↓
GlobalExceptionHandler
       ↓
HTTP 503

Approved user-facing message:

บริการ AI ไม่พร้อมใช้งาน

Do not silently return fabricated AI responses.

Do not treat an Ollama failure as a successful recommendation.

25. DTO Rules

Use small DTOs for API and LLM communication.

Do not expose JPA entities directly to the LLM.

Do not add unnecessary fields.

The recommendation response should follow the approved response contract.

The compare explanation response should follow the approved response contract.

Do not change existing API contracts unless explicitly required.

26. Existing API Preservation

Existing APIs must continue to behave as before unless the approved plan explicitly changes them.

In particular, do not unnecessarily modify:

product APIs

favorite APIs

comparison APIs

authentication APIs

category APIs

brand APIs

The recommendation feature should integrate with existing functionality instead of duplicating it.

27. Testing

Prefer real verification.

Backend

When appropriate:

compile with Maven

run existing tests

run relevant tests

verify API endpoints

verify request/response JSON

verify HTTP status

verify database-backed behavior

verify authentication behavior

verify Ollama integration

verify error handling

Frontend

When appropriate:

build Angular frontend

run relevant tests

verify affected pages

verify API integration

Recommendation Testing

Test at least:

Mode 1

valid category query

category + brand query

price constraint

unsupported/gibberish query

no-category behavior

real database products

LLM narration

Ollama unavailable behavior

Mode 2

logged-out behavior

logged-in behavior

favorite-based behavior

exclusion of favorited products where required

real database products

Mode 3

valid real product IDs

comparison explanation

invalid product IDs

Ollama unavailable behavior

Guardrail

Verify that the LLM cannot introduce unauthorized product names into the response.

28. Safe Inspection Commands

Generally safe without approval:

git status
git diff
git log
git branch

Reading source files.

Searching the repository.

Inspecting directory structure.

Checking Java version.

Checking Maven version.

Checking Node/npm version.

Checking Ollama availability.

Checking installed Ollama models.

Read-only SQL queries.

Inspecting JAR contents.

Inspecting compiled classes.

Running compilation.

Running tests.

Running non-destructive verification.

Creating temporary files for inspection.

Inspection commands must not modify project data.

29. Existing User Changes

Never overwrite, discard, or revert user changes without approval.

Before broad modifications:

inspect relevant files

preserve unrelated changes

check git diff

do not reset the working tree

do not use destructive Git commands

If an existing user change conflicts with the approved implementation:

STOP.

Explain the conflict.

Ask the user how to proceed.

30. Dependencies

Ask for approval before:

adding Maven dependencies

removing Maven dependencies

upgrading Maven dependencies

downgrading Maven dependencies

changing Spring Boot version

changing Spring versions

adding npm packages

removing npm packages

upgrading important frontend dependencies

downgrading important frontend dependencies

changing dependency management

Prefer the existing dependency set.

Do not change dependencies merely because another implementation is easier.

31. Configuration

Ask for approval before significant changes to:

application.properties
application.yml
.env
Docker configuration
Docker Compose
environment variables
secrets
database connection
ports
deployment configuration
build configuration
runtime configuration

Small configuration changes explicitly required by the approved plan may be implemented as part of that plan.

However, report those changes clearly in the stage completion report.

Never print or expose secrets.

Never commit secrets.

32. Security

Ask before changing:

Spring Security

authentication

authorization

JWT

password handling

CORS

CSRF

security filters

public/private endpoint rules

access-control behavior

Security changes must be justified against the approved plan.

33. Git Rules

The current implementation work should remain on the approved project branch.

The expected branch for this work is:

Tatphong-Update

Read-only commands are allowed:

git status
git diff
git log
git branch

Ask before:

git add
git commit
git push
git pull
git merge
git rebase
git reset
git revert

Never commit or push automatically.

Never discard user changes.

34. Docker Rules

The PostgreSQL environment may use the existing Docker setup.

Do not modify Docker Compose without approval.

Do not:

change services

change ports

change volumes

change images

add Ollama to Compose

remove services

without approval.

Read-only Docker inspection is allowed.

Examples:

docker ps
docker compose ps
docker logs <container>

Do not run destructive Docker commands without approval.

35. No Unnecessary Architecture

Do NOT introduce:

RAG

vector database

embeddings

fine-tuning

a second recommendation algorithm

a second product-selection mechanism

a second comparison system

a second Favorites system

full JPA entity serialization

fake/demo products

unrelated AI frameworks

unrelated model providers

unnecessary microservices

unnecessary database changes

unrelated architecture modernization

unless explicitly approved.

The current architecture should remain:

Angular
   ↓
Spring Boot
   ↓
Existing Backend Logic
   ↓
PostgreSQL
   ↓
Small DTO
   ↓
Ollama / Qwen
   ↓
Thai Narration

36. Scope Control

Do not implement "nice to have" changes.

Do not perform:

unrelated refactoring

UI redesign

naming cleanup across unrelated files

dependency modernization

architecture modernization

database optimization

unrelated performance work

unrelated security changes

unrelated formatting

unrelated feature changes

If you discover an improvement:

mention it in the report

do not implement it unless approved

37. Error Handling

When an error occurs:

Report the actual error.

Identify the likely cause based on evidence.

Inspect relevant code/configuration.

Apply a fix if it is inside the approved scope.

Verify the fix.

Report the result.

Do not hide errors.

Do not claim success because a command partially completed.

If fixing the error requires:

dependency changes

database changes

security changes

Git changes

major configuration changes

STOP and request approval.

38. Logical Work Stages

Work should proceed in logical stages.

For each stage:

Inspect relevant existing code.

Implement the required changes.

Run appropriate non-destructive verification.

Review the result.

Report the result.

Continue to the next approved stage when no approval is required.

Do not stop after every individual file.

Do not ask repeatedly for approval when the action is already covered by the approved plan.

39. Stage Completion Report

After each logical stage, report:

Stage Complete

Completed

Files created

Files modified

Important implementation changes

Relevant behavior implemented

Verification

Commands/checks performed

Build result

Test result

Endpoint verification

Clearly distinguish:

Implemented

Compiled

Unit tested

Manually tested

Integration tested

End-to-end tested

Issues

Report:

Errors

Warnings

Unresolved issues

Limitations

Important assumptions

If none:

None.

Next Step

Explain:

what will be implemented next

whether approval is required

Do not claim something works unless it has actually been verified.

40. Do Not Claim Unverified Success

Never say:

"It works."

"Everything is correct."

"The endpoint works."

"The model works."

"The integration works."

unless appropriate verification has actually been performed.

Instead say:

Implemented but not yet verified.

Compiled successfully.

Unit test passed.

Manual API test passed.

Integration test passed.

End-to-end test passed.

Use evidence.

41. Stop Conditions

STOP and ask for approval if:

the approved plan is ambiguous

a new architectural decision is required

a dependency must change

database changes are required

security behavior must change

important configuration must change

Git state must change

a destructive operation is required

a file outside the approved scope must be modified

existing user changes may be overwritten

the implementation materially expands the project scope

the implementation conflicts with an existing project constraint

Do not guess when the decision could materially affect the project.

42. Communication Style

Keep communication concise and practical.

Do not repeatedly ask:

Should I continue?

when the next implementation step is already covered by the approved plan.

Continue through the approved implementation stage.

Only interrupt when:

approval is actually required

an important ambiguity exists

a destructive/risky operation is required

implementation conflicts with the approved plan

dependency/configuration/database/security/Git approval is required

When asking for approval, explain the reason first.

43. Final Verification

Before declaring the implementation complete:

Review all changed files.

Check for unintended changes.

Run the appropriate backend build.

Run relevant tests.

Build the frontend when applicable.

Verify required API behavior.

Verify LLM integration.

Verify error handling.

Check git diff.

Check git status.

Do NOT commit or push automatically.

Final report must contain:

Implementation

What was implemented.

Files Changed

Files created or modified.

Verification

Commands/tests performed and their results.

Known Issues

Anything unresolved.

Git Status

Whether changes are committed or uncommitted.

44. Important Final Rule

The user has already approved the implementation plan.

Therefore:

Normal source-code implementation explicitly required by the approved plan should proceed continuously without asking for approval for every file.

However, these still require explicit approval:

Database changes

Dependencies

Important configuration changes

Security changes

Git operations

Destructive operations

Docker/Docker Compose changes

Work outside the approved scope

Keep the user informed through logical stage reports rather than interrupting every individual coding step.