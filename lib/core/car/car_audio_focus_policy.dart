/// Standard Android audio-focus actions for automotive movie playback.
///
/// Navigation's `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` (-3) is handled
/// independently from competing media's permanent `AUDIOFOCUS_LOSS` (-1):
/// head units with headrest-only navigation can ignore -3, whereas full-cabin
/// navigation mixing can duck the live player to 35%.
enum CarAudioFocusAction {
  ignore,
  duckVolume,
  pauseTemporarily,
  pauseUntilUserPlay,
  resume,
}

CarAudioFocusAction carAudioFocusAction(
  int focus, {
  bool duckOnNavigation = false,
}) => switch (focus) {
  -3 => duckOnNavigation ? CarAudioFocusAction.duckVolume : CarAudioFocusAction.ignore,
  -2 => CarAudioFocusAction.pauseTemporarily,
  -1 => CarAudioFocusAction.pauseUntilUserPlay,
  1 => CarAudioFocusAction.resume,
  _ => CarAudioFocusAction.ignore,
};
