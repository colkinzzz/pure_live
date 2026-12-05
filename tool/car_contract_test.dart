import 'dart:io';

import '../lib/core/car/car_audio_focus_policy.dart';
import '../lib/core/car/car_cache_bucket.dart';
import '../lib/core/car/car_grid_policy.dart';
import '../lib/core/car/car_network_policy.dart';
import '../lib/core/car/car_window_state.dart';

void _expect(bool condition, String message) {
  if (!condition) {
    throw AssertionError(message);
  }
}

void main() {
  // 1. CarWindowState contracts for Zeekr SA8295 (2560x1600 full & 1696x1600 right split)
  final fullWindow = CarWindowState.fromMap({
    'schemaVersion': 1,
    'isAutomotive': true,
    'isInMultiWindowMode': false,
    'hostWindowState': 'full',
    'width': 2560.0,
    'height': 1600.0,
    'maximumWidth': 2560.0,
    'maximumHeight': 1600.0,
    'widthRatio': 1.0,
    'insetLeft': 0.0,
    'insetTop': 64.0,
    'insetRight': 0.0,
    'insetBottom': 96.0,
  });
  _expect(fullWindow.supported, 'Full window must be supported');
  _expect(fullWindow.canUseImmersive, 'Full window allows immersive fullscreen');
  _expect(!fullWindow.isSplit, 'Full window is not split');

  final rightSplit = CarWindowState.fromMap({
    'schemaVersion': 1,
    'isAutomotive': true,
    'isInMultiWindowMode': false,
    'hostWindowState': 'split',
    'width': 1696.0,
    'height': 1600.0,
    'maximumWidth': 2560.0,
    'maximumHeight': 1600.0,
    'widthRatio': 1696.0 / 2560.0,
    'insetLeft': 0.0,
    'insetTop': 64.0,
    'insetRight': 0.0,
    'insetBottom': 96.0,
  });
  _expect(rightSplit.supported, 'Right split window must be supported');
  _expect(!rightSplit.canUseImmersive, 'Right split must forbid hiding system bars');
  _expect(rightSplit.isSplit, 'Right split must report isSplit=true');

  final multiWindowFullOverride = CarWindowState.fromMap({
    'schemaVersion': 1,
    'isAutomotive': true,
    'isInMultiWindowMode': true,
    'hostWindowState': 'full',
  });
  _expect(multiWindowFullOverride.hostWindowState == 'split', 'Multi-window forces split');
  _expect(!multiWindowFullOverride.canUseImmersive, 'Multi-window cannot hide system bars');

  final unknownWindow = CarWindowState.fromMap({'schemaVersion': 1, 'hostWindowState': 'unknown'});
  _expect(!unknownWindow.canUseImmersive, 'Unknown window state must not authorize immersive');

  final badSchema = CarWindowState.fromMap({'schemaVersion': 99, 'hostWindowState': 'full'});
  _expect(!badSchema.supported, 'Unsupported schema version falls back safely');

  // 2. CarAudioFocusPolicy contracts (iQIYI-style movie focus)
  _expect(
    carAudioFocusAction(-3, duckOnNavigation: false) == CarAudioFocusAction.ignore,
    'Headrest nav (-3 with duck off) must ignore',
  );
  _expect(
    carAudioFocusAction(-3, duckOnNavigation: true) == CarAudioFocusAction.duckVolume,
    'Cabin nav (-3 with duck on) must duck volume',
  );
  _expect(
    carAudioFocusAction(-2) == CarAudioFocusAction.pauseTemporarily,
    'Transient loss (-2) must pause temporarily',
  );
  _expect(
    carAudioFocusAction(-1) == CarAudioFocusAction.pauseUntilUserPlay,
    'Permanent loss (-1) must pause without stealing back',
  );
  _expect(
    carAudioFocusAction(1) == CarAudioFocusAction.resume,
    'Focus gain (+1) must resume',
  );
  _expect(
    carAudioFocusAction(99) == CarAudioFocusAction.ignore,
    'Unknown focus code must be ignored',
  );

  // 3. 5G Ethernet & tunnel recovery contracts
  _expect(
    CarNetworkPolicy.isHighSpeed(hasWifi: false, hasEthernet: true),
    'SA8295 5G Ethernet must be treated as high-speed',
  );
  _expect(
    !CarNetworkPolicy.shouldUseCellularQuality(hasWifi: false, hasEthernet: true, hasMobile: true),
    'Ethernet + mobile must prefer high quality rather than cellular cap',
  );
  _expect(
    CarNetworkPolicy.shouldUseCellularQuality(hasWifi: false, hasEthernet: false, hasMobile: true),
    'Pure mobile must use cellular quality preference',
  );

  final budget = CarRecoveryBudget();
  _expect(budget.nextDelay() == const Duration(seconds: 1), 'Backoff #1 must be 1s');
  _expect(budget.nextDelay() == const Duration(seconds: 2), 'Backoff #2 must be 2s');
  _expect(budget.nextDelay() == const Duration(seconds: 4), 'Backoff #3 must be 4s');
  _expect(budget.nextDelay() == const Duration(seconds: 8), 'Backoff #4 must be 8s');
  _expect(budget.nextDelay() == const Duration(seconds: 8), 'Backoff caps at 8s');
  budget.reset();
  _expect(budget.nextDelay() == const Duration(seconds: 1), 'Reset restores 1s backoff');

  // 4. Cache bucket & grid policy contracts (under 1.20x UI scale)
  _expect(CarCacheBucket.snap(410) == 480, 'Split card width snaps to 480');
  _expect(CarCacheBucket.snap(460) == 480, 'Full card width snaps to 480');
  _expect(CarCacheBucket.snap(900) == 960, 'Large cover snaps to 960');
  _expect(CarCacheBucket.snap(2000) == 1280, 'Oversize clamps to 1280');

  const fullLogicalWidth = 2560.0 / 1.20; // ~2133dp
  const splitLogicalWidth = 1696.0 / 1.20; // ~1413dp
  _expect(CarGridPolicy.roomCrossAxisCount(fullLogicalWidth) == 4, 'Fullscreen shows 4 room columns');
  _expect(CarGridPolicy.roomCrossAxisCount(splitLogicalWidth) == 3, 'Right split shows 3 room columns');
  _expect(CarGridPolicy.areaCrossAxisCount(fullLogicalWidth) == 6, 'Fullscreen shows 6 area columns');
  _expect(CarGridPolicy.areaCrossAxisCount(splitLogicalWidth) == 5, 'Right split shows 5 area columns');
  _expect(
    CarGridPolicy.shouldExtendSideNav(viewportWidth: fullLogicalWidth, isSplit: false),
    'Fullscreen extends side nav',
  );
  _expect(
    !CarGridPolicy.shouldExtendSideNav(viewportWidth: splitLogicalWidth, isSplit: true),
    'Right split compacts side nav',
  );

  // 5. Static source contracts
  final carManifest = File('android/app/src/car/AndroidManifest.xml').readAsStringSync();
  _expect(
    carManifest.contains('com.ryanheise.audioservice.AudioService') &&
        carManifest.contains('tools:node="remove"'),
    'Car manifest must remove AudioService so Zeekr Media Center stays clean',
  );
  _expect(
    carManifest.contains('com.ryanheise.audioservice.MediaButtonReceiver'),
    'Car manifest must remove MediaButtonReceiver',
  );

  final gradle = File('android/app/build.gradle.kts').readAsStringSync();
  _expect(gradle.contains('isCarBuild'), 'build.gradle.kts must define isCarBuild');
  _expect(
    gradle.contains('useLegacyPackaging = !isCarBuild'),
    'build.gradle.kts must disable legacy packaging (force ZIP_STORED) for car builds',
  );
  _expect(
    gradle.contains('if (!isCarBuild)'),
    'build.gradle.kts must gate google-services plugin for car builds',
  );

  final kernelService = File('lib/core/player/kernel/player_kernel_service.dart').readAsStringSync();
  _expect(
    kernelService.contains('CarAudioFocusDriver') && kernelService.contains('CarConfig.isCar'),
    'PlayerKernelService must route car builds to CarAudioFocusDriver',
  );

  final mainDart = File('lib/main.dart').readAsStringSync();
  _expect(mainDart.contains('CarViewport'), 'main.dart must mount CarViewport');
  _expect(
    !mainDart.contains('child: resultWidget,\n                      );\n                    }),\n                  );\n                  return resultWidget;'),
    'main.dart must not create a self-referential resultWidget closure',
  );

  stdout.writeln('All PureLive Car contract checks PASSED.');
}
