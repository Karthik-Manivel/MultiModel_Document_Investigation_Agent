# Large sample documents (fictional)

> **Both documents are entirely fictional.** They were written for the DocuMind demonstration. The organisations, people, places and figures are invented. Every page or section carries a "FICTIONAL DOCUMENT" notice.

These two documents describe the same programme from two different points of view. Several facts were planted deliberately: some agree, some conflict and some are weak, so you can check whether DocuMind finds them.

| File | Type | Size | Extracted | Author (fictional) |
| --- | --- | --- | --- | --- |
| [zebp-annual-programme-review-fy2025.pdf](zebp-annual-programme-review-fy2025.pdf) | PDF, 14 pages, with tables, a running footer and page numbers | 23,201 bytes | 14,131 characters → 20 chunks, page numbers available | ZEBP Programme Office (the programme reporting on itself) |
| [zebp-independent-assurance-review.docx](zebp-independent-assurance-review.docx) | DOCX, with headings and tables | 40,897 bytes | 9,083 characters → 13 chunks, no page numbers (DOCX) | Harbourline Assurance Partners (independent Gate 3 review) |

Scenario: the Northbridge Regional Transit Authority is replacing 150 diesel buses with battery-electric buses (the Zero-Emission Bus Programme, ZEBP). The approved budget is 142.0 million USD, and grant funding must be drawn down by 31 March 2027.

## Document map

### Annual Programme Review FY2025 (PDF)

| Page | Content |
| --- | --- |
| 1 | Title, document control, reporting period (1 Oct 2024 to 30 Sep 2025) |
| 2 | 1. Executive summary: AMBER-GREEN, "on track" for 142.0M and December 2026, key points |
| 3 | 2. Background and objectives, funding (85.0M grant, 31 Mar 2027 deadline), governance |
| 4 | 3. Fleet deployment: delivery tranches T1–T5 |
| 5 | 4. Charging infrastructure: Riverside (commissioned Mar 2025); Eastgate energisation moved from Q4 2025 to **Q2 2026**; interim mobile chargers |
| 6 | 5. Budget: spend 96.4M, **forecast at completion 139.8M (2.2M below budget)** |
| 7 | 6. Reliability: **availability 91.3%**, counting partial-day hours; MDBF 14,200 km; failure causes |
| 8 | 7. Energy and emissions: 1.21 kWh/km; **9,650 t CO2 avoided (estimate, 2023 grid factor, not verified)** |
| 9 | 8. Ridership +4.2% and 86% satisfaction |
| 10 | 9. Workforce: 410/520 drivers trained; 46 of 60 HV technicians |
| 11 | 10. Risks R1–R6 (Eastgate slip, battery degradation, door-controller software, electricity price, winter range, ...) |
| 12 | 11. Schedule milestones: **all 150 buses by December 2026, "On track"** |
| 13 | Appendix A. KPIs |
| 14 | Appendix B. Glossary and methodology |

### Independent Assurance Review, Gate 3 (DOCX)

| Section | Content |
| --- | --- |
| 1 | Purpose and scope: fieldwork Oct–Nov 2025; emissions calculation **not** re-performed |
| 2 | Overall assessment: **not on track** for budget or schedule; availability definition differs from the Board KPI |
| 3 | Fleet delivery: **confirms** 120 delivered and 112 in service |
| 4 | Cost: three omitted items (+3.6, +1.1, +3.1) → **forecast 147.6M, 5.6M over budget**; up to 2.0M grant exposure |
| 5 | Schedule: utility letter of 28 Oct 2025 → **Eastgate energisation September 2026; full fleet not before March 2027** |
| 6 | Reliability: Board-approved full-day definition (CPB-2023-17) → **86.7%**, below the 90% target; month-by-month table for both definitions |
| 7 | Battery health: 3.1% loss is based on **only 20 buses (T1)**; telematics export missing for the other 100 delivered buses |
| 8 | Emissions: 9,650 t **not verified**; the outdated 2023 grid factor was used |
| 9 | Workforce: **agrees**; 46 of 60 HV technicians, only 3 of 14 new roles filled |
| 10–11 | Recommendations and management response |
| Appendix | Documents reviewed |

## Planted facts

| Topic | Annual Programme Review (PDF) | Independent Assurance Review (DOCX) | Expected result |
| --- | --- | --- | --- |
| Buses delivered / in service | 120 / 112 at 30 Sep 2025 (p. 2, 4) | Confirmed 120 / 112 | **Agreement**, a finding |
| Budget / cost | Forecast 139.8M, 2.2M **below** 142.0M (p. 2, 6) | Forecast 147.6M, 5.6M **above** 142.0M | **Conflict** |
| Eastgate energisation | Q2 2026 (p. 2, 5, 12) | September 2026 (utility letter) | **Conflict** (schedule) |
| Full fleet in service | December 2026, "On track" (p. 2, 12) | Unlikely before March 2027 | **Conflict** (schedule) |
| Fleet availability | 91.3%, above the 90% target (p. 7) | 86.7% under the Board definition, below target | **Conflict**, explained by the definitions |
| Battery degradation | 3.1% vs a 4% warranty threshold | Sample of only 20 buses, too small | **Weak evidence / caveat** |
| Emissions avoided | 9,650 t, unverified estimate (p. 8) | Not verified; outdated grid factor | **Gap / limitation** |
| HV technician shortfall | 46 of 60 (p. 10) | Agrees; recruitment slow | **Agreement**, a risk |
| Hydrogen fuel-cell buses | Not mentioned | Not mentioned | **Insufficient evidence** if asked |

## Try it

The easiest way is the script, which uploads both files, investigates and saves everything:

```bash
./scripts/demo-large-documents.sh                 # app must be running on http://localhost:8080
```

Or run it by hand:

```bash
curl -F "file=@samples/large/zebp-annual-programme-review-fy2025.pdf" http://localhost:8080/api/documents/upload
curl -F "file=@samples/large/zebp-independent-assurance-review.docx"  http://localhost:8080/api/documents/upload

curl -X POST http://localhost:8080/api/investigations -H 'Content-Type: application/json' -d '{
  "question": "Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?",
  "maxSubQuestions": 5,
  "topK": 8
}'
```

**Expected outcome:**
- conflicts on budget/schedule (139.8M or 142.0M / December 2026 vs 147.6M / March 2027) and on availability (91.3% vs 86.7%);
- findings on reliability details, battery data limited to 20 buses, and the risk register;
- PDF citations with page numbers; DOCX citations marked "Page unavailable".

The recorded run is in [docs/demo/large-documents](../../docs/demo/large-documents/README.md).

**Insufficient-evidence question:** *"How many hydrogen fuel-cell buses will Northbridge buy, and what price per kilogram was agreed in the hydrogen supply contract?"* The expected result is `INSUFFICIENT`, with every sub-question `UNANSWERED` and no conclusions.

LLM output varies from run to run, so wording, the number of sub-questions and findings, and which planted conflicts appear can differ between runs and models. Raising `topK` (for example to 8) gives the Analyst more passages to compare. With `topK` 5 a recorded run found only the availability conflict.
