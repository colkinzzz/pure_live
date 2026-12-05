import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pure_live/domains/live/presentation/playback/widgets/layout/live_play_content.dart';
import 'package:pure_live/domains/live/presentation/playback/widgets/video_player/video_controller_panel.dart';

void main() {
  test('Car live room uses desktopSplit (video left, danmaku right) in both full and split sizes', () {
    expect(
      resolveLivePlayNormalLayout(
        width: 2133,
        isPortraitSource: false,
        splitBySourceOrientation: false,
      ),
      LivePlayNormalLayoutKind.desktopSplit,
    );
    expect(
      resolveLivePlayNormalLayout(
        width: 1413,
        isPortraitSource: false,
        splitBySourceOrientation: false,
      ),
      LivePlayNormalLayoutKind.desktopSplit,
    );
  });

  test('Car top action slots hide phone battery and PiP buttons', () {
    final leading = resolveTopActionLeadingSlots(fullscreen: true, android: true, car: true);
    expect(leading, contains(TopActionLeadingSlot.back));
    expect(leading, contains(TopActionLeadingSlot.datetime));
    expect(leading, isNot(contains(TopActionLeadingSlot.battery)));

    final trailing = resolveTopActionTrailingSlots(fullscreen: true, android: true, windows: false, car: true);
    expect(trailing, isNot(contains(TopActionTrailingSlot.battery)));
    expect(trailing, isNot(contains(TopActionTrailingSlot.pip)));
    expect(trailing, contains(TopActionTrailingSlot.audioOnly));
  });

  testWidgets('LivePlayNormalLayout renders side-by-side split cleanly at 1413x1333 right split', (tester) async {
    tester.view.physicalSize = const Size(1413, 1333);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: LivePlayNormalLayout(
            video: ColoredBox(color: Colors.black),
            resolution: SizedBox(height: 48),
            danmaku: ColoredBox(color: Colors.white),
            showPanel: true,
            isPortraitSource: false,
            splitBySourceOrientation: false,
          ),
        ),
      ),
    );

    expect(tester.takeException(), isNull);
    expect(find.byKey(const ValueKey('live-play-desktop-split')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-play-desktop-video')), findsOneWidget);
    expect(find.byKey(const ValueKey('live-play-desktop-panel')), findsOneWidget);
  });
}
