# R7.4 planetary impact reproduction

Permanent regression: [PlanetShipImpactRegressionTest.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/PlanetShipImpactRegressionTest.java).

The test advances the production `GameSimulation` path used by the authoritative server. It starts the generated starter spacecraft about 43.58 mm from the generated planet with a closing normal velocity of 203.418 m/s and a tangential velocity of 2.87 × 10⁻⁶ m/s. Fatigue history is empty and the spacecraft starts at 100/100 integrity.

## Resolved contact

With one caller-sized physics subdivision, the rigid solver reports one impact at 0.000211831656 s:

| Quantity | Result |
| --- | ---: |
| Pre-impact normal speed in fixture | −203.418 m/s |
| Pre-impact tangential speed in fixture | 2.87180586 × 10⁻⁶ m/s |
| Solver contact speed before, normal | −203.369442 m/s |
| Solver contact speed before, tangent | −0.894610041 m/s |
| Solver contact speed after, normal | 40.6738884 m/s |
| Normal impulse | 216.285251 N·s |
| Tangential impulse | 86.5141002 N·s |
| Normal effective mass | 0.620273739 kg |

The tiny difference between fixture velocity and event contact velocity comes from free flight and rotating contact-point motion before the event. The solver values are taken from the resolved impact that the structural damage system consumes.

The same fixture was advanced once with 100 subdivisions. It produced one impact at 0.000212500000 s and a normal impulse of 216.26841162 N·s, versus 216.28525058 N·s with one subdivision (0.01684 N·s, or 0.0078%, difference). Tangential impulse and estimated stress remain within the test's 0.01% relative tolerance. Both runs reduce integrity from 100 to 0, apply 100 damage points, and record failure at that run's own resolved impact time. The test requires the two event times to agree within 1 µs and each failure time to exactly match its resolved impact time.

## Materials and estimate

The starter spacecraft uses the configured light-alloy preset: density 2700 kg/m³, yield 250 kPa, ultimate 3 MPa, instantaneous resistance 20 kPa per integrity point, sustained resistance 50 MPa·s per point, fatigue threshold 10 kPa, fatigue capacity 100 kPa, fatigue resistance 10 kPa per point, and a 10 s exposure window. Its configured impact duration and area are 4 ms and 0.02 m².

The planet uses the configured rocky preset: density 3000 kg/m³, yield 100 MPa, ultimate 1 GPa, instantaneous resistance 10 MPa per integrity point, sustained resistance 100 GPa·s per point, fatigue threshold 1 MPa, fatigue capacity 1 GPa, fatigue resistance 10 MPa per point, and a 60 s exposure window. Its configured impact duration and area are 10 ms and 1,000,000 m².

The estimator selects the longer duration (10 ms) and smaller area (0.02 m²). It reports 21,628.5251 N normal force, 8,651.41002 N tangential force, 23,294.6344 N resultant force, and 1,164,731.72 Pa average stress. This stress is above the spacecraft's full-integrity effective yield (250 kPa) and below its effective ultimate strength (3 MPa).

Against the full pre-impact integrity, the model computes 45.736586 instantaneous damage points and 106.473172 accumulated-exposure damage points. Their sum exceeds 100, so the spacecraft reaches 0 integrity at the collision event, is marked failed, and does not enter catastrophic failure. The applied damage is capped at 100. This reproduces damage through a real solver event; it does not tune material strength to force destruction.

## Conclusion and limits

This controlled high-speed planetary collision does not survive as an operational spacecraft. It resolves to a wreck by integrity depletion. The result identifies no missing collision-to-damage processing in this reproduction. The manually observed bounce-and-survive report is not reproduced with this fixture, so this result does not determine what happened in a different gameplay setup.

The reported forces and stress are model averages, not peak contact measurements. They come from `hypot(Jnormal, Jtangent) / (duration × area)` using the configured longer duration and smaller area. Fatigue adds the qualifying impact exposure to the retained rolling window. The model intentionally permits one below-ultimate impact to exhaust integrity through instantaneous damage plus fatigue exposure.

An earlier Moon probe used an overlapping setup and produced no resolved structural impact; its tiny-step server-fault assertion also observed no fault. It was not a valid reproduction of this issue and is not retained as a regression. The independent R7 review, probes, output, and fixtures remain preserved in this directory.

R7.4 keeps the current failed-projectile removal policy. The solver's residual projectile momentum disappears when that projectile is removed; the retained head-on launcher probe measured 0.714 kg·m/s lost after the target received 14.286 of 15 kg·m/s. This milestone does not add debris or transfer the remaining momentum elsewhere.
