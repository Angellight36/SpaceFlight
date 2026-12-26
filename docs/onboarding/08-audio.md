# 8. Audio

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: interaction](07-interaction.md) · [Next: networking](09-networking.md)

There is no meaningful game audio subsystem in this revision. The production sources and dependencies of the three subprojects, root app and both Engine source views show no wired audio backend, sound asset loader, playback sources, mixer, listener or per-game audio settings. Diagnostic beeps and the workspace completion notifier are separate from game presentation. `VisualSnapshot.Emitter` is visual thruster metadata, and a native contact count is physics diagnostics. There is no evidence either produces sound.

## How playback would work

A sound asset is encoded sample data, commonly in a lossless or compressed file with sample rate and channels. **Decoding** produces PCM, the numeric samples fed to a sound device. A short effect can be decoded and kept ready in memory, often allowing fast replay. A long cue can be **streamed** by decoding chunks into a buffer as the playback clock consumes them. Streaming reduces retained memory and creates an underrun risk if data misses its deadline. An **audio source** is a voice playing an asset with state such as position, pitch, gain and loop mode. The **listener** represents the observer, with axes and sometimes velocity. Mixer inputs can include positional sources, UI and music, all converted and summed into output device channels.

“Channel” can mean the left/right sample channels of stereo, a logical mix bus for effects, UI or music, or a device output channel. These are different from throttle channels. **Gain** scales sample amplitude. Decibels express gain logarithmically using `20 log10(amplitude ratio)`. A gain of 0.5 is approximately -6 dB. Voices added together can exceed the output range and distort, so mixers use gain staging and sometimes limiting. Practical resource ownership includes decoded buffers, streaming readers, voice reuse, pause/stop semantics, and closing the mixer/device at shutdown. The device pulls audio at its own cadence, independent of simulation or render rate.

## Spatial sound and game events

Spatial presentation may pan a sound according to relative direction, change gain with distance, and model source directionality or occlusion. Distance attenuation is a chosen amplitude curve. For a free-field simplification, doubling distance halves amplitude outside a reference radius. A moving source/listener changes observed frequency by the radial speed along the propagation path. **Doppler** uses motion in consistent axes and a specified propagation speed. Deep-space reference frames and timescales make a raw universe-coordinate subtraction or unfiltered warp-relative velocity especially questionable for audio. Relative transforms in the listener's frame already offer a way to compute sensible local direction and distance.

A useful conceptual separation is event generation, presentation policy, and playback. An authoritative collision observation might contain participants/materials, impulse, step time and position. Client policy can decide whether that observation merits a sound, collapse repeated contacts and pick gain/asset, and submit a small playback request. The mixer need not know how Jolt found the contact. Local UI confirmation can use a distinct cue when an accepted result arrives, or immediate pointer feedback when a button activates. A persistent thruster loop could instead be keyed to a stable component ID and smoothed from published throttle. Current full snapshots can skip intermediate observations, so they are poor guarantees for every transient impact sound. A future event stream would need delivery and deduplication semantics.

| Intended sound | What determines whether it should be heard |
| --- | --- |
| Physical sound | A medium and propagation path, relative source/listener motion, and acoustic properties. Ordinary airborne sound cannot propagate in a vacuum. A structure can carry vibration, and a pressurized interior can carry airborne sound. |
| Gameplay effect | Designed information or atmosphere, potentially presenting an effect the observer would not physically hear. |
| UI cue | A local action or authoritative result, independent of scene position. |
| Music or other non-diegetic audio | Presentation policy and mix preferences, independent of collision and orbital laws. |

An editor camera can be the listener if sound should communicate what is being observed. A future character or cockpit can own listening position and medium if sound describes what the player inhabits. The two can differ when inspecting a distant craft. The project needs a decision about what its fictional laws model, especially vacuum, interior pressure, structure-bound vibration and time warp. Java can provide local playback primitives, while device/backend choices for streaming and spatial audio depend on the scope. A reusable backend could own sample and voice lifetimes, leaving event mapping and fiction in SpaceFlight. No such owner or worker exists at this revision.
