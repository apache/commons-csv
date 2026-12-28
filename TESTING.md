<!--
Licensed to the Apache Software Foundation (ASF) under one or more
contributor license agreements. See the NOTICE file distributed with
this work for additional information regarding copyright ownership.
The ASF licenses this file to You under the Apache License, Version 2.0
(the "License"); you may not use this file except in compliance with
the License. You may obtain a copy of the License at

    https://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
-->

# Testing and Code Quality

This document describes the testing and code quality tools configured for the WebApp module.

## 1. Unit Testing

Run the WebApp unit tests:

```bash
cd webapp
mvn clean test
```

## 2. Code Coverage - JaCoCo

JaCoCo measures the code coverage of the WebApp tests.

The minimum required line coverage is 70%.

Run:

```bash
mvn clean verify
```

HTML report:

`webapp/target/site/jacoco/index.html`

## 3. Mutation Testing - PiTest

PiTest evaluates the effectiveness of unit tests by introducing artificial code changes (mutations).

Run:

```bash
mvn test-compile org.pitest:pitest-maven:mutationCoverage
```

HTML report:

`webapp/target/pit-reports/index.html`

## 4. Current Results

- JaCoCo Line Coverage: 88%
- PiTest Line Coverage: 94%
- PiTest Mutation Coverage: 88%
- PiTest Test Strength: 100%

These results represent the current local test execution and may change when tests or application code are modified.