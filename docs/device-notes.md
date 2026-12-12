# Device notes

## Motorola Edge 30 – back camera ID 0 (main camera)

Checked in Stage 2 (Stage2CheckActivity).

| Value              | Result         |
|--------------------|----------------|
| Min focus distance | 10.0 diopters (closest = 10 cm) |
| Focus calibration  | APPROXIMATE    |
| Hardware level     | LEVEL_3        |
| MANUAL_SENSOR      | yes            |
| AF mode OFF        | yes            |

Decision: manual focus is fully supported. Continue with the plan.

- Focus range: 0.0 (infinity) to 10.0 diopters (10 cm)
- Diopter values are approximate: shown distances are estimates
- Only one back camera is visible to apps (ID 0)
- LEVEL_3 means RAW capture is possible (option for later)