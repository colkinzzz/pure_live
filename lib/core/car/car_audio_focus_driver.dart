import 'dart:async';
import 'dart:io' show Platform;
import 'dart:math' as math;

import 'package:audio_session/audio_session.dart';
import 'package:media_core/media_core.dart' show KernelAudioDriver, PlayerHandle, PlayerHandlePlayback;
import 'package:pure_live/core/car/car_audio_focus_policy.dart';
import 'package:pure_live/core/car/car_config.dart';

/// Automotive movie audio-focus driver (`USAGE_MEDIA + CONTENT_TYPE_MOVIE`).
///
/// Behaves like in-car video apps (e.g. iQIYI Car): does NOT initialize
/// `AudioService` or expose a `MediaBrowserService`, so the Zeekr Media Center
/// never shows a persistent Pure Live media-source icon. When live playback
/// starts, it requests standard `AUDIOFOCUS_GAIN` to pause competing car music;
/// when car music takes permanent focus (`-1`), it pauses cleanly without
/// stealing focus back.
final class CarAudioFocusDriver implements KernelAudioDriver {
  CarAudioFocusDriver({required bool Function() duckOnNavigation})
    : _duckOnNavigation = duckOnNavigation;

  final bool Function() _duckOnNavigation;

  PlayerHandle? _active;
  PlayerHandle? _interruptedHandle;
  PlayerHandle? _duckedHandle;
  double? _volumeBeforeDuck;

  StreamSubscription<dynamic>? _playbackSub;
  StreamSubscription<void>? _noisySub;

  bool _initialized = false;
  bool _disposed = false;
  bool _hasFocus = false;
  bool _pausedByFocus = false;
  Future<void> _focusQueue = Future<void>.value();

  Future<void> initialize() async {
    if (_initialized || _disposed || !Platform.isAndroid) return;
    _initialized = true;
    try {
      final session = await AudioSession.instance;
      await session.configure(
        const AudioSessionConfiguration(
          avAudioSessionCategory: AVAudioSessionCategory.playback,
          androidAudioAttributes: AndroidAudioAttributes(
            contentType: AndroidAudioContentType.movie,
            usage: AndroidAudioUsage.media,
          ),
          androidAudioFocusGainType: AndroidAudioFocusGainType.gain,
          androidWillPauseWhenDucked: true,
        ),
      );
      _noisySub = session.becomingNoisyEventStream.listen((_) {
        _interruptedHandle = null;
        final handle = _active;
        if (handle != null && handle.playback.isPlaying) {
          _pausedByFocus = true;
          unawaited(handle.pause());
        }
      }, onError: (_) {});
    } catch (_) {
      // Head units or tests without audio_session continue playing normally.
    }
  }

  Future<void> dispose() async {
    if (_disposed) return;
    _disposed = true;
    await _playbackSub?.cancel();
    _playbackSub = null;
    await _noisySub?.cancel();
    _noisySub = null;
    await _restoreDuck();
    _active = null;
    _interruptedHandle = null;
    _hasFocus = false;
    await _abandonFocus();
  }

  @override
  void onPlayerActivated(PlayerHandle handle) {
    if (_disposed) return;
    if (identical(_active, handle)) {
      if (handle.playback.isPlaying && !_hasFocus) {
        _enqueueFocus(() => _requestFocus());
      }
      return;
    }

    unawaited(_playbackSub?.cancel());
    _playbackSub = null;
    unawaited(_restoreDuck());

    _active = handle;
    _interruptedHandle = null;
    _pausedByFocus = false;

    if (handle.playback.isPlaying) {
      _enqueueFocus(() => _requestFocus());
    }

    _playbackSub = handle.playbackStream.listen(
      (_) => _onPlaybackChanged(handle),
      onError: (_) {},
      onDone: () {
        if (identical(_active, handle)) {
          onPlayerDeactivated();
        }
      },
    );
  }

  @override
  void onPlayerDeactivated() {
    if (_disposed) return;
    unawaited(_playbackSub?.cancel());
    _playbackSub = null;
    unawaited(_restoreDuck());
    _active = null;
    _interruptedHandle = null;
    _pausedByFocus = false;
    _hasFocus = false;
    _enqueueFocus(() => _abandonFocus());
  }

  void _onPlaybackChanged(PlayerHandle handle) {
    if (_disposed || !identical(_active, handle)) return;
    if (handle.playback.isPlaying) {
      _pausedByFocus = false;
      if (!_hasFocus) {
        _enqueueFocus(() => _requestFocus());
      }
      return;
    }
    if (!_pausedByFocus) {
      _interruptedHandle = null;
      unawaited(_restoreDuck());
    }
  }

  void _enqueueFocus(Future<void> Function() task) {
    _focusQueue = _focusQueue.then((_) => task()).catchError((Object _) {});
  }

  Future<void> _requestFocus() async {
    if (_disposed || !Platform.isAndroid || _active == null) return;
    try {
      final manager = AndroidAudioManager();
      final granted = await manager.requestAudioFocus(
        AndroidAudioFocusRequest(
          gainType: AndroidAudioFocusGainType.gain,
          audioAttributes: const AndroidAudioAttributes(
            usage: AndroidAudioUsage.media,
            contentType: AndroidAudioContentType.movie,
          ),
          // Receive raw AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK callbacks so
          // headrest vs full-cabin navigation policy stays explicit.
          willPauseWhenDucked: true,
          onAudioFocusChanged: (focus) {
            unawaited(_onCarFocus(focus.index));
          },
        ),
      );
      _hasFocus = granted;
    } catch (_) {
      _hasFocus = false;
    }
  }

  Future<void> _abandonFocus() async {
    if (!Platform.isAndroid) return;
    try {
      await AndroidAudioManager().abandonAudioFocus();
    } catch (_) {}
  }

  Future<void> _restoreDuck() async {
    final saved = _volumeBeforeDuck;
    final owner = _duckedHandle;
    _volumeBeforeDuck = null;
    _duckedHandle = null;
    if (saved == null || owner == null || !identical(owner, _active)) return;
    final current = owner.playback.volume;
    final expectedDucked = saved * CarConfig.carDuckVolumeFactor;
    final tolerance = math.max(0.05, saved * 0.05);
    if ((current - expectedDucked).abs() <= tolerance) {
      try {
        await owner.setVolume(saved);
      } catch (_) {}
    }
  }

  Future<void> _onCarFocus(int focus) async {
    if (_disposed) return;
    final handle = _active;
    switch (carAudioFocusAction(focus, duckOnNavigation: _duckOnNavigation())) {
      case CarAudioFocusAction.ignore:
        return;
      case CarAudioFocusAction.duckVolume:
        if (handle == null || !handle.playback.isPlaying || _volumeBeforeDuck != null) {
          return;
        }
        final saved = handle.playback.volume;
        _duckedHandle = handle;
        _volumeBeforeDuck = saved;
        try {
          await handle.setVolume(saved * CarConfig.carDuckVolumeFactor);
        } catch (_) {}
        return;
      case CarAudioFocusAction.pauseUntilUserPlay:
        _hasFocus = false;
        _interruptedHandle = null;
        await _restoreDuck();
        if (handle != null && handle.playback.isPlaying) {
          _pausedByFocus = true;
          try {
            await handle.pause();
          } catch (_) {}
        }
        return;
      case CarAudioFocusAction.pauseTemporarily:
        _hasFocus = false;
        await _restoreDuck();
        if (handle != null && handle.playback.isPlaying) {
          _interruptedHandle = handle;
          _pausedByFocus = true;
          try {
            await handle.pause();
          } catch (_) {}
        }
        return;
      case CarAudioFocusAction.resume:
        _hasFocus = true;
        _pausedByFocus = false;
        await _restoreDuck();
        final owner = _interruptedHandle;
        _interruptedHandle = null;
        if (owner != null && identical(owner, handle) && !owner.playback.isPlaying) {
          try {
            await owner.play();
          } catch (_) {}
        }
        return;
    }
  }
}
