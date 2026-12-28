# Live cutscenes

Edit `fabric/src/main/resources/halo3mc/cutscenes.json`. Each ID identifies one part. A milestone in `campaign.json` or the operator command `/halo3 cutscene <id>` starts a sequence. Use a disposable test world for commands because some stages create permanent encounters and structures.

## Authoring

- Use a unique ID up to 64 characters. Give every shot a positive duration and cover `0` through `duration` exactly, without gaps or overlaps. The next shot owns a shared boundary.
- Positions are blocks relative to the stage anchor, ordered right, up, forward. The anchor yaw sets forward. `from` and `to` move the camera. `look` aims it. Optional `lookTo` moves the target over the shot. A live actor supplied by the stage takes priority over the authored target. `fov` is a positive scale.
- A `motion` array animates the staged focus prop. Use increasing `time` values in authored seconds starting at zero. Each `offset` is relative to the resting pose. End at `[0, 0, 0]` so the final frame matches the persistent prop. Only the rendered model moves. Collision stays at rest.
- Optional `next` chains another part at the same anchor. The chain shares a single skip and cleanup. Follow-up parts use their own camera and dialogue without restaging actors. Cycles and missing links are invalid.
- Set `scene` to a script ID. Each part stretches its shot and motion timing together to accommodate longer dialogue. The client warms the camera chunks and waits for the staged focus before starting dialogue. After eight seconds it logs a warning and uses the available scene. The server bounds protection with a timeout if a viewer disconnects or fails to acknowledge completion.

## Verify

Close Minecraft first. From `fabric` with the project JDK, run these individually.

```powershell
.\gradlew.bat runRigClient -PrigMaps "-Drig.cutscene=opening"
.\gradlew.bat runRigClient -PrigMaps "-Drig.cutscene=spire_meeting,fob_drop"
.\gradlew.bat runRigClient -PrigMaps "-Drig.pilot=true"
```

`opening` starts a fresh campaign in the rig. It samples both parts, waits for the natural handoff and walks forward past the hangar sill. Other IDs stage individual scenes on generated terrain, capture three frames and exercise early close. Screenshots stay under the ignored rig directory. The pilot run captures the overview, the forward head-brow scope (2.2x optic with Halo targeting visor), and the dorsal top-turret optic looking down after swapping weapons. It checks that scope stays active across the switch, then toggles off.

The opening depends on the local converted ship model, its collision hull and native physics. The side deck avoids the open shaft pits. The landing search fits the full bay footprint to nearby surface heights without editing terrain. It cannot guarantee a clear hull on every steep, wooded or ocean seed.
