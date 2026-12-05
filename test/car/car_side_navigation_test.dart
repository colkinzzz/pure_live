import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pure_live/core/car/car_config.dart';
import 'package:pure_live/core/car/car_grid_policy.dart';
import 'package:pure_live/core/car/widgets/car_side_navigation.dart';

void main() {
  List<CarSideNavigationDestination> buildDestinations(List<String> tapped) => [
    const CarSideNavigationDestination(
      navigationIndex: 0,
      label: '关注',
      icon: Icon(Icons.favorite_border),
      selectedIcon: Icon(Icons.favorite),
    ),
    const CarSideNavigationDestination(
      navigationIndex: 1,
      label: '热门',
      icon: Icon(Icons.local_fire_department_outlined),
      selectedIcon: Icon(Icons.local_fire_department),
    ),
    CarSideNavigationDestination.action(
      label: '搜索',
      icon: const Icon(Icons.search),
      onPressed: () => tapped.add('search'),
    ),
  ];

  testWidgets('CarSideNavigation renders extended 136dp rail in fullscreen without overflow', (tester) async {
    final tapped = <String>[];
    int? selected;
    tester.view.physicalSize = const Size(2133, 1333);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Row(
            children: [
              CarSideNavigation(
                header: const Icon(Icons.menu),
                destinations: buildDestinations(tapped),
                selectedIndex: 0,
                onDestinationSelected: (idx) => selected = idx,
                extended: CarGridPolicy.shouldExtendSideNav(viewportWidth: 2133, isSplit: false),
              ),
              const Expanded(child: SizedBox.expand()),
            ],
          ),
        ),
      ),
    );

    expect(tester.takeException(), isNull);
    final navSize = tester.getSize(find.byType(CarSideNavigation));
    expect(navSize.width, 136);

    final btnSize = tester.getSize(find.byKey(const ValueKey('car-nav-destination-0')));
    expect(btnSize.height, greaterThanOrEqualTo(CarConfig.minTouchTarget));

    await tester.tap(find.byKey(const ValueKey('car-nav-destination-1')));
    expect(selected, 1);

    await tester.tap(find.byKey(const ValueKey('car-nav-destination-2')));
    expect(tapped, ['search']);
  });

  testWidgets('CarSideNavigation switches to 84dp compact rail in right split-screen', (tester) async {
    tester.view.physicalSize = const Size(1413, 1333);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Row(
            children: [
              CarSideNavigation(
                header: const Icon(Icons.menu),
                destinations: buildDestinations([]),
                selectedIndex: 0,
                onDestinationSelected: (_) {},
                extended: CarGridPolicy.shouldExtendSideNav(viewportWidth: 1413, isSplit: true),
              ),
              const Expanded(child: SizedBox.expand()),
            ],
          ),
        ),
      ),
    );

    expect(tester.takeException(), isNull);
    final navSize = tester.getSize(find.byType(CarSideNavigation));
    expect(navSize.width, 84);
  });
}
