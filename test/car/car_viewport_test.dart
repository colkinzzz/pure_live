import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pure_live/core/car/widgets/car_viewport.dart';

void main() {
  testWidgets('CarViewport reserves minimum vehicle bar insets and deducts them from IME', (tester) async {
    tester.view.physicalSize = const Size(1413, 1333);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    MediaQueryData? innerMediaQuery;
    Rect? childRect;
    final childKey = GlobalKey();

    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(
            size: Size(1413, 1333),
            viewPadding: EdgeInsets.only(top: 20, bottom: 30),
            viewInsets: EdgeInsets.only(bottom: 320),
          ),
          child: CarViewport(
            minimumTop: 53,
            minimumBottom: 80,
            child: Builder(
              builder: (context) {
                innerMediaQuery = MediaQuery.of(context);
                return SizedBox.expand(key: childKey);
              },
            ),
          ),
        ),
      ),
    );

    await tester.pump();
    childRect = tester.getRect(find.byKey(childKey));

    expect(childRect.top, closeTo(33, 0.01));
    expect(childRect.bottom, closeTo(1333 - 80, 0.01));
    expect(innerMediaQuery!.viewInsets.bottom, closeTo(240, 0.01));
    expect(innerMediaQuery!.viewPadding.bottom, 0);
  });
}
