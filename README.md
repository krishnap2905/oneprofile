# OneProfile — Customer Identity Resolution Engine

[![CI](https://github.com/YOUR_USERNAME/oneprofile/actions/workflows/ci.yml/badge.svg)](https://github.com/YOUR_USERNAME/oneprofile/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/java-21-orange)
![Dependencies](https://img.shields.io/badge/runtime%20dependencies-0-brightgreen)
![License](https://img.shields.io/badge/license-MIT-green)

## Overview

**Problem:** CRMs fill up with duplicates. The same customer appears as "Krishna Patel", "K. Patel" and
"KRISHNA PATEL" with different emails and phone formats, so reports overcount customers, segments are
wrong and people get the same message twice.

**Solution:** a Java engine that finds duplicate records, merges them into one **golden record** per real
person, and exposes the result through a REST API and a web UI, including a real-time check that stops a
duplicate before it is created.

**Approach:**
- **Normalize:** nicknames (Bob → Robert), Gmail dots and `+tags`, phone and address formats, accents.
- **Block:** overlapping keys (email, phone, surname Soundex, address) so only likely matches are compared.
- **Score:** Fellegi-Sunter style weighted evidence per field using Jaro-Winkler and Soundex, implemented from scratch.
- **Cluster:** union-find links pairwise matches into customers.
- **Golden record:** survivorship rules pick the best value for each field.
- **Pure Java 21:** the HTTP server, JSON and algorithms use only the JDK. JUnit tests, GitHub Actions CI, Docker.

**Result:** on 10,000 messy records from 6,025 real people: **100.0% precision, 97.2% recall, 98.6% F1**,
with blocking skipping **99.7%** of the 50 million possible comparisons. Full run: about 1.3 seconds.

---

## Features

| | |
|---|---|
| **Batch deduplication** | Resolves a full customer file into golden records, with accuracy measured against ground truth |
| **Real-time check** | `POST /api/customers/check` answers "is this person already in the CRM?" before a record is created |
| **Explainable matches** | Every decision lists its evidence, e.g. `+6.0 same email`, `-8.0 first name differs` |
| **Golden records** | Best name, newest email (older ones kept as alternates), consistent phone format, latest full address |
| **Human review queue** | Borderline pairs (score 4 to 6) are held for a person instead of being merged |
| **Unmerge** | Split a wrongly merged record back out with one call |
| **Bring your own data** | Run on any CSV export with `--csv` |

---

## How it works

```mermaid
flowchart LR
    A[Raw records<br/>web, app, store, support] --> B[Normalize]
    B --> C[Block<br/>email, phone, Soundex, address keys]
    C --> D[Score pairs<br/>Jaro-Winkler + weighted evidence]
    D -->|score >= 6| E[Union-find clusters]
    D -->|4 to 6| R[Review queue]
    E --> F[Golden records]
    F --> G[REST API + web UI]
```

**1. Normalize** ([`Normalizer.java`](src/main/java/io/oneprofile/normalize/Normalizer.java)).
Most duplicates differ in format, not content. Names are lower-cased, accents folded and nicknames
expanded. Emails drop `+tags`, and Gmail addresses drop dots (Gmail ignores them). Phones keep their last
10 digits, so `+1 (717) 555-0101` equals `717.555.0101`. Streets use standard abbreviations.

**2. Block** ([`Blocker.java`](src/main/java/io/oneprofile/blocking/Blocker.java)).
Comparing every pair of 10,000 records is ~50 million comparisons. Instead, records are grouped by
overlapping keys: exact email, exact phone, surname Soundex plus first initial (both name orders), and ZIP
plus house number. Only records sharing a key are compared: 137,000 pairs, while still covering 99.9% of
true duplicate pairs.

**3. Score** ([`MatchScorer.java`](src/main/java/io/oneprofile/match/MatchScorer.java)).
Each field adds or subtracts evidence, weighted by how unlikely an accidental agreement is:

| Field | Agrees | Disagrees |
|---|---|---|
| Email | +6.0 | -1.0 (people have several) |
| Phone | +5.0 | -1.0 |
| Last name (Jaro-Winkler ≥ 0.95) | +3.0 | -4.0 |
| First name (incl. nicknames, initials) | +1.5 to +2.5 | -2.0 to -8.0 |
| Street / ZIP | +2.0 / +1.0 | -0.5 / -1.0 |

Missing fields add nothing. The large first-name penalty keeps **family members** who share a surname,
phone and address apart, the classic false merge. Pairs scoring 6+ merge; 4 to 6 go to review.

**4. Cluster** ([`UnionFind.java`](src/main/java/io/oneprofile/cluster/UnionFind.java)).
A disjoint-set with path compression and union by size turns pairwise matches into customers: if A
matches B and B matches C, all three are one person.

**5. Golden record** ([`Survivorship.java`](src/main/java/io/oneprofile/golden/Survivorship.java)).
Full names beat initials, the most recent email wins (others are kept), phones are reformatted
consistently, and the most recent complete address is used so city, state and ZIP stay consistent.

### Similarity algorithms, from scratch

[`Similarity.java`](src/main/java/io/oneprofile/similarity/Similarity.java) implements **Jaro-Winkler**,
**American Soundex** and a token-based similarity for addresses. Tests check them against published
reference values (`martha`/`marhta` = 0.961, `Tymczak` = T522).

### Test data with a known answer

[`SyntheticDataGenerator.java`](src/main/java/io/oneprofile/data/SyntheticDataGenerator.java) creates people
and then writes messy duplicates of them, the way real CRMs collect them: nicknames, initials, typos,
upper case, Gmail dot and `+tag` variants, new emails, reformatted or missing phones, abbreviated addresses,
house moves and swapped first/last names. It also plants hard negatives: different people with the same
common name, and family members sharing a phone and home. Because every record carries its true person ID,
accuracy is measured, not guessed.

---

## Quick start

Requires Java 21 and Maven.

```bash
mvn -B verify                                   # compile and run the tests
java -jar target/oneprofile.jar run              # batch run on 10,000 synthetic records
java -jar target/oneprofile.jar serve            # web UI and API at http://localhost:8080
java -jar target/oneprofile.jar run --csv my_customers.csv   # your own data
```

Or with Docker:

```bash
docker build -t oneprofile . && docker run -p 8080:8080 oneprofile
```

Example output:

```
OneProfile: resolved 10,000 records into 6,120 customers in 1,331 ms
  Duplicates merged     3,880
  Pairs compared        137,333 of 49,995,000 possible (99.73% avoided by blocking)
  Pending human review  702 pairs

Accuracy vs ground truth (6,025 real customers)
  Precision 100.0%   Recall 97.2%   F1 98.6%   Blocking recall 99.9%
```

## REST API

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/api/stats` | Totals, accuracy, score distribution |
| `GET` | `/api/customers?q=patel` | Search golden records |
| `GET` | `/api/customers/{id}` | Golden record, source records and match evidence |
| `POST` | `/api/customers/check` | Is this a duplicate? Does not save |
| `POST` | `/api/customers` | Save a record, merging it if it matches |
| `POST` | `/api/records/{id}/unmerge` | Split a record out of its customer |
| `GET` | `/api/review` | Borderline pairs for a human |
| `POST` | `/api/dedupe/run` | Re-run the full batch |

```bash
curl -X POST localhost:8080/api/customers/check \
  -d '{"firstName":"Mike","lastName":"MARTIN","email":"MichaelMartin45+promo@outlook.com","phone":"706 821 9030"}'
```

```json
{
  "decision": "MATCH",
  "customerId": "CUS-00009",
  "candidates": [{
    "record": { "recordId": "R00010", "firstName": "Michael", "lastName": "Martin", "...": "..." },
    "match": { "score": 16.5, "decision": "MATCH",
               "reasons": ["+6.0 same email", "+5.0 same phone",
                           "+3.0 last name matches (JW 1.00)", "+2.5 first name matches (JW 1.00)"] }
  }]
}
```

## Project structure

```
src/main/java/io/oneprofile/
├── normalize/Normalizer.java        cleaning rules: nicknames, emails, phones, streets
├── similarity/Similarity.java       Jaro-Winkler, Soundex, token similarity
├── blocking/Blocker.java            blocking keys and candidate pairs
├── match/MatchScorer.java           weighted evidence and thresholds
├── cluster/UnionFind.java           disjoint-set clustering
├── golden/Survivorship.java         golden record rules
├── engine/ResolutionEngine.java     batch run, real-time check, add, unmerge
├── eval/Evaluator.java              pairwise precision, recall, F1, blocking recall
├── data/                            synthetic generator and CSV reader/writer
├── json/Json.java                   dependency-free JSON writer and parser
├── api/ApiServer.java               REST API on the JDK HTTP server
└── Main.java                        CLI: run | serve
src/main/resources/static/index.html web UI
src/test/java/                       JUnit 5 tests (16)
```

## Tests

`mvn verify` runs 16 tests covering: Jaro-Winkler and Soundex against published values; normalization
rules; real duplicates matching; family members and same-name strangers **not** matching; swapped names;
union-find transitivity and unmerge; accuracy targets (precision ≥ 98%, recall ≥ 93%, 99%+ comparisons
skipped); real-time check, add and unmerge; golden record rules; CSV and JSON round trips.

## Roadmap

- Learn the field weights from labelled pairs (logistic regression / EM) instead of setting them by hand
- PostgreSQL storage and incremental re-clustering
- Spring Boot service layer and OpenAPI docs
- Phonetic matching tuned for South Asian names (Double Metaphone)

## License

MIT
