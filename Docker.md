<!---

&#x20;Licensed to the Apache Software Foundation (ASF) under one or more

&#x20;contributor license agreements.  See the NOTICE file distributed with

&#x20;this work for additional information regarding copyright ownership.

&#x20;The ASF licenses this file to You under the Apache License, Version 2.0

&#x20;(the "License"); you may not use this file except in compliance with

&#x20;the License.  You may obtain a copy of the License at



&#x20;     https://www.apache.org/licenses/LICENSE-2.0



&#x20;Unless required by applicable law or agreed to in writing, software

&#x20;distributed under the License is distributed on an "AS IS" BASIS,

&#x20;WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.

&#x20;See the License for the specific language governing permissions and

&#x20;limitations under the License.

\-->

\# Docker Report



\## Files

\- `webapp/Dockerfile`: builds the CSV Analyzer web app (Spring Boot, Java 21).

\- `webapp/docker-compose.yml`: runs the web app together with PostgreSQL.

\- `.github/workflows/docker-build.yml`: builds and pushes the image to DockerHub.



\## Dockerfile

Multi-stage build. The first stage (`maven:3.9-eclipse-temurin-21`) compiles the project. The second stage (`eclipse-temurin:21-jre`) only contains the JRE and the final JAR, so the image is smaller and has fewer tools an attacker could use. The app runs as a non-root user (`appuser`).



\## docker-compose.yml

\- `web`: the app, port 8080, `restart: on-failure`, healthcheck on port 8080.

\- `db`: `postgres:16` with the named volume `db\_data`, a `pg\_isready` healthcheck, and `restart: on-failure`.

\- `web` starts only when `db` is healthy (`depends\_on` with `service\_healthy`).

\- Database credentials come from a `.env` file that is not committed. The repository contains `.env.example` with dummy values.



\## Anti-patterns avoided

\- No `:latest` base images: tags are fixed.

\- No secrets in the Dockerfile or compose file.

\- `COPY` instead of `ADD`.

\- Not running as root.

\- Build tools are not shipped in the final image.

\- `.dockerignore` keeps `target/`, IDE files and `.git` out of the build context.

\- Dependencies are downloaded in a separate layer to use the cache.



\## Audit of the reference workflow

1\. \*\*Trigger:\*\* `workflow\_run` on the CI/CD workflow with `conclusion == 'success'`, so it runs only after a successful pipeline.

2\. \*\*Secrets:\*\* DockerHub username and token are GitHub secrets, not stored in the file.

3\. \*\*Multi-platform:\*\* `linux/amd64` and `linux/arm64`, so the image runs on PCs, Apple Silicon Macs and ARM servers.

4\. \*\*Caching:\*\* `cache-from` and `cache-to` with `type=gha` reuse layers between runs.

5\. \*\*Metadata:\*\* `docker/metadata-action` generates tags automatically (`latest` and the commit SHA).



\## DockerHub image

Published automatically by `docker-build.yml` after the CI/CD pipeline succeeds on `master`:

`docker pull ayoubdahhech/csv-analyzer:latest`

Tags: `latest` and `sha-<commit>`. Platforms: linux/amd64, linux/arm64.

