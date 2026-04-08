Test Case Generator for REST APIs using OpenAPI Specifications
1. Project Overview

The Test Case Generator System is a software tool that automatically generates executable test cases for REST APIs using OpenAPI specifications.

The system analyzes an OpenAPI JSON/YAML specification and produces:

Automated API test cases

Executable test artifacts

API test coverage reports

The system uses a hybrid approach:

Rule-Based Test Generation

LLM-Based Semantic Test Generation

The generated tests can be exported as:

JUnit test files

REST Assured test suites

Postman collections

The system also generates a coverage report that measures:

Endpoint coverage

Response code coverage


2. Goals of the System

Primary objectives:

Automate API test case generation

Improve test coverage

Reduce manual testing effort

Generate executable test artifacts

Use LLMs to generate semantic edge-case tests

Provide test coverage analysis


3. System Architecture

The system follows a modular layered architecture.

Main layers:

User Interface Layer
Controller Layer
Parsing Layer
Test Generation Layer
Validation Layer
Artifact Generation Layer
Coverage Analysis Layer
External AI Service Integration

4. High-Level System Workflow

System workflow:

User uploads OpenAPI specification
        ↓
OpenAPI specification is parsed
        ↓
API metadata is extracted
        ↓
Rule-based test cases are generated
        ↓
LLM-based semantic test cases are generated
        ↓
Test cases are validated and deduplicated
        ↓
Executable artifacts are generated
        ↓
Coverage metrics are computed
        ↓
Artifacts and coverage reports are returned to user

5. Technology Stack
Backend

Recommended:

Language: Python
Framework: FastAPI

Alternative:

Node.js + Express
LLM Integration

Use:

LangChain
OpenAI / Gemini API

Tasks handled by LLM:

Semantic test case generation

Edge-case detection

Negative test scenario creation

Parsing

Library options:

python-openapi
openapi-schema-validator
pyyaml
Artifact Generation

Libraries:

Jinja2 templates

Used for generating:

JUnit tests
REST Assured tests
Postman collections
Coverage Computation

Custom implementation.

Coverage metrics:

endpoint_coverage = tested_endpoints / total_endpoints
response_code_coverage = tested_response_codes / total_response_codes

6. System Components
6.1 Test Case Generator Controller

Main orchestrator of the system.

Responsibilities:

Handle user request
Trigger parsing
Trigger test generation
Trigger validation
Trigger artifact generation
Trigger coverage analysis
Return final results

Methods:

generateTests(specification)
getResults()
6.2 OpenAPI Parser Component

Responsible for parsing the OpenAPI specification.

Input:

OpenAPI JSON or YAML

Output:

API metadata

Extracts:

Endpoints
HTTP methods
Parameters
Schemas
Request bodies
Response codes
Authentication
Constraints

Functions:

parseSpecification()
extractEndpoints()
extractSchemas()
extractConstraints()
6.3 Rule-Based Test Engine

Generates deterministic test cases.

Techniques used:

Boundary value analysis
Invalid input testing
Constraint violation testing
Parameter combination testing

Examples:

Missing required parameter
Invalid data type
Boundary value
Empty body
Invalid authentication

Functions:

generateRuleBasedTests(apiMetadata)
6.4 LLM Integration Component

Uses LLM to generate semantic test cases.

Purpose:

Generate intelligent edge cases
Generate contextual scenarios
Generate unusual combinations

Example generated tests:

Large payload input
Unusual parameter combinations
Security related inputs
Unexpected data types

Functions:

generateSemanticTests(apiMetadata)

Uses:

LangChain
External LLM API
6.5 Test Validation Component

Validates generated test cases.

Responsibilities:

Remove duplicates
Ensure schema compliance
Ensure valid API structure
Remove redundant tests

Functions:

validateTests(testCases)
removeDuplicates(testCases)
6.6 Artifact Generation Component

Converts test cases into executable formats.

Outputs:

JUnit test files
REST Assured test files
Postman collections

Subcomponents:

JUnitExporter
RESTAssuredExporter
PostmanExporter

Functions:

generateJUnit(testCases)
generateRESTAssured(testCases)
generatePostmanCollection(testCases)
6.7 Coverage Analysis Component

Computes API test coverage.

Metrics:

endpoint coverage
response code coverage
method coverage

Functions:

computeEndpointCoverage()
computeResponseCoverage()
generateCoverageReport()

Output:

coverage_report.json
coverage_report.html

7. Data Structures
APISpecification
specId
version
format
endpoints
schemas
constraints
Endpoint
endpointId
path
httpMethod
parameters
requestSchema
responseCodes
authenticationRequired
TestCase
testId
testType
endpoint
inputData
expectedResponse

Test types:

RULE_BASED
SEMANTIC
CoverageReport
reportId
endpointCoverage
responseCodeCoverage
generatedTime

8. API Endpoints

Backend API routes.

Upload Specification
POST /upload-spec

Request:

multipart/form-data

Response:

specId
status
Generate Tests
POST /generate-tests

Request:

specId

Response:

testCount
artifactLinks
Get Coverage Report
GET /coverage/{specId}

Response:

coverage metrics
Download Artifacts
GET /download-tests/{specId}

Returns:

zip file

9. Project Directory Structure

Recommended structure:

test-case-generator/

backend/
    main.py
    config.py

parser/
    openapi_parser.py
    schema_extractor.py

generation/
    rule_based_generator.py
    semantic_generator.py

validation/
    validator.py
    deduplicator.py

artifacts/
    junit_exporter.py
    restassured_exporter.py
    postman_exporter.py

coverage/
    coverage_analyzer.py
    coverage_report.py

llm/
    llm_service.py
    prompts.py

models/
    api_specification.py
    endpoint.py
    testcase.py
    coverage_report.py

utils/
    file_utils.py
    json_utils.py

tests/

10. LLM Prompt Design

Example prompt:

Given the following REST API specification, generate edge-case test scenarios.

API Endpoint:
POST /users

Parameters:
name (string, required)
age (integer)

Generate test cases including:
- boundary inputs
- invalid data
- security edge cases
- unexpected combinations

Output format:

JSON structured test cases

11. Output Artifacts

Generated artifacts include:

/generated-tests
    junit/
    restassured/
    postman/

Example:

generated-tests/
    junit/UserApiTest.java
    postman/collection.json

12. Coverage Report Format

Example JSON:

{
  "endpointCoverage": 85,
  "responseCodeCoverage": 78,
  "totalEndpoints": 20,
  "testedEndpoints": 17
}

13. Error Handling

Errors handled:

Invalid OpenAPI file
Parsing failure
LLM API failure
Test validation errors
Artifact generation errors

Each error returns:

error_code
error_message

14. Security Considerations
Validate uploaded files
Limit file size
Sanitize inputs
Secure API keys
Rate limit LLM calls

15. Future Improvements

Potential improvements:

Mutation testing
Test prioritization
CI/CD integration
GraphQL support
API mocking
Security vulnerability testing

16. Expected Outputs

Final system produces:

Executable test files
Postman collections
Coverage report
Structured test cases

17. Deployment Environment

Recommended deployment:

Client: Web Browser
Server: Application Server
External: LLM API
Optional: CI/CD pipeline

Communication protocols:

HTTP/HTTPS
REST API

18. Execution Pipeline
Right now the workflow is high-level. Cursor needs a precise function flow.
System Execution Pipeline

1. upload-spec endpoint receives OpenAPI file
2. parser converts OpenAPI → APISpecification object
3. metadata extractor builds Endpoint objects
4. rule_based_generator generates deterministic tests
5. semantic_generator generates LLM tests
6. validator merges + removes duplicates
7. artifact_generator produces test files
8. coverage_analyzer computes coverage
9. artifacts stored in generated-tests directory
10. results returned to user

19. Define TestCase JSON Format
Add:

{
  "testId": "TC001",
  "endpoint": "/users",
  "method": "POST",
  "description": "Missing required parameter",
  "input": {
    "body": {},
    "query": {},
    "headers": {}
  },
  "expected": {
    "status": 400
  },
  "type": "RULE_BASED"
}

Without this, generators will be inconsistent.

20. Define API Metadata Structure
APIMetadata

endpoints: [
  {
    path
    method
    parameters
    request_schema
    response_codes
    authentication_required
  }
]

21. Add Dependencies
Dependencies

fastapi
uvicorn
pydantic
pyyaml
langchain
openai
jinja2
python-multipart

Installation:

pip install fastapi uvicorn pydantic pyyaml langchain openai jinja2 python-multipart

22. Add Environment Variables

LLM requires keys.
Environment Variables

OPENAI_API_KEY=
LLM_MODEL=gpt-4o
MAX_LLM_TESTS=20

23. Artifact Generation Templates

Example JUnit template:

@Test
public void test_{testId}() {
    given()
        .body({body})
    .when()
        .post("{endpoint}")
    .then()
        .statusCode({expectedStatus});
}

24. Define Coverage Algorithm
endpointCoverage =
  number_of_endpoints_with_tests
  /
  total_number_of_endpoints

responseCodeCoverage =
  tested_response_codes
  /
  total_documented_response_codes

25. Define Error Response Format
{
  "error": {
    "code": "INVALID_SPEC",
    "message": "Uploaded OpenAPI specification is invalid"
  }
}

26. Define Storage
storage/

uploaded_specs/
generated_tests/
coverage_reports/

27. Add Run Instructions
Run Server

uvicorn backend.main:app --reload

28. Development Goals for Cursor AI

Cursor AI should:

Build backend architecture

Implement OpenAPI parser

Implement rule-based test generator

Integrate LLM test generation

Implement validation system

Generate test artifacts

Compute coverage metrics

Expose REST API endpoints

Support artifact download

