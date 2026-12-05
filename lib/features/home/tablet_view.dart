import 'package:remixicon/remixicon.dart';
import 'package:pure_live/core/index.dart';
import 'package:pure_live/core/consts/app_consts.dart';
import 'package:pure_live/core/car/car_config.dart';
import 'package:pure_live/core/car/car_grid_policy.dart';
import 'package:pure_live/core/car/car_window_service.dart';
import 'package:pure_live/core/car/widgets/car_side_navigation.dart';

class HomeTabletView extends StatelessWidget {
  final Widget body;
  final int index;
  final List<String> activeMenuIds;
  final bool showRecord;
  final void Function(int) onDestinationSelected;

  const HomeTabletView({
    super.key,
    required this.body,
    required this.index,
    required this.activeMenuIds,
    required this.showRecord,
    required this.onDestinationSelected,
  });

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: Builder(
          builder: (context) {
            final List<NavigationRailDestination> destinations = [];
            final List<int> virtualToRealMap = [];

            for (String id in activeMenuIds) {
              final menu = HomeMenu.fromId(id);
              if (menu != null) {
                virtualToRealMap.add(menu.index);

                switch (menu) {
                  case HomeMenu.favorites:
                    destinations.add(
                      NavigationRailDestination(
                        icon: const Icon(Remix.heart_3_line),
                        selectedIcon: const Icon(Remix.heart_3_fill),
                        label: Text(i18n('favorites_title')),
                      ),
                    );
                    break;
                  case HomeMenu.popular:
                    destinations.add(
                      NavigationRailDestination(
                        icon: const Icon(Remix.fire_line),
                        selectedIcon: const Icon(Remix.fire_fill),
                        label: Text(i18n('popular_title')),
                      ),
                    );
                    break;
                  case HomeMenu.areas:
                    destinations.add(
                      NavigationRailDestination(
                        icon: const Icon(Remix.apps_2_line),
                        selectedIcon: const Icon(Remix.apps_2_fill),
                        label: Text(i18n('areas_title')),
                      ),
                    );
                    break;
                  case HomeMenu.record:
                    destinations.add(
                      NavigationRailDestination(
                        icon: const Icon(Remix.download_2_line),
                        selectedIcon: const Icon(Remix.download_2_fill),
                        label: Text(i18n('record_center')),
                      ),
                    );
                    break;
                }
              }
            }

            int? activeSelectedIndex;
            final pos = virtualToRealMap.indexOf(index);
            if (pos >= 0 && pos < destinations.length) {
              activeSelectedIndex = pos;
            } else {
              activeSelectedIndex = null;
            }

            if (CarConfig.isCar) {
              return LayoutBuilder(
                builder: (context, constraints) {
                  return Obx(() {
                    final carWindow = CarWindowService.instance.state.value;
                    final extended = CarGridPolicy.shouldExtendSideNav(
                      viewportWidth: constraints.maxWidth,
                      isSplit: carWindow.isSplit,
                    );
                    final carDestinations = <CarSideNavigationDestination>[
                      for (final id in activeMenuIds)
                        if (HomeMenu.fromId(id) case final menu?)
                          switch (menu) {
                            HomeMenu.favorites => CarSideNavigationDestination(
                              navigationIndex: menu.index,
                              label: i18n('favorites_title'),
                              icon: const Icon(Remix.heart_3_line),
                              selectedIcon: const Icon(Remix.heart_3_fill),
                            ),
                            HomeMenu.popular => CarSideNavigationDestination(
                              navigationIndex: menu.index,
                              label: i18n('popular_title'),
                              icon: const Icon(Remix.fire_line),
                              selectedIcon: const Icon(Remix.fire_fill),
                            ),
                            HomeMenu.areas => CarSideNavigationDestination(
                              navigationIndex: menu.index,
                              label: i18n('areas_title'),
                              icon: const Icon(Remix.apps_2_line),
                              selectedIcon: const Icon(Remix.apps_2_fill),
                            ),
                            HomeMenu.record => CarSideNavigationDestination(
                              navigationIndex: menu.index,
                              label: i18n('record_center'),
                              icon: const Icon(Remix.download_2_line),
                              selectedIcon: const Icon(Remix.download_2_fill),
                            ),
                          },
                      CarSideNavigationDestination.action(
                        label: i18n('search_live'),
                        icon: const Icon(CustomIcons.search),
                        onPressed: () => Get.toNamed(RoutePath.kSearch),
                      ),
                      if (SettingsService.to.app.enableMultiView.v)
                        CarSideNavigationDestination.action(
                          label: i18n('multiview_title'),
                          icon: const Icon(Remix.layout_grid_line),
                          onPressed: AppNavigator.toMultiview,
                        ),
                      CarSideNavigationDestination.action(
                        label: i18n('toolbox_title'),
                        icon: const Icon(Remix.link),
                        onPressed: () => Get.toNamed(RoutePath.kToolbox),
                      ),
                      CarSideNavigationDestination.action(
                        label: i18n('settings_title'),
                        icon: const Icon(Remix.settings_5_line),
                        onPressed: () => Get.toNamed(RoutePath.kSettings),
                      ),
                    ];
                    return Row(
                      children: [
                        CarSideNavigation(
                          header: const Center(child: MenuButton()),
                          destinations: carDestinations,
                          selectedIndex: index,
                          onDestinationSelected: onDestinationSelected,
                          extended: extended,
                        ),
                        const VerticalDivider(width: 1),
                        Expanded(
                          child: destinations.isEmpty
                              ? AppStatusView(
                                  type: AppStatusType.empty,
                                  icon: Remix.menu_2_fill,
                                  title: i18n('no_menu_title'),
                                  subtitle: i18n('no_menu_subtitle'),
                                )
                              : body,
                        ),
                      ],
                    );
                  });
                },
              );
            }

            return Row(
              children: [
                NavigationRail(
                  groupAlignment: 0.9,
                  labelType: NavigationRailLabelType.all,
                  leading: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      const Padding(padding: EdgeInsets.all(12), child: MenuButton()),
                      Obx(
                        () => SettingsService.to.app.enableMultiView.v
                            ? Padding(
                                padding: const EdgeInsets.only(top: 0, bottom: 12, left: 12, right: 12),
                                child: IconButton(
                                  onPressed: AppNavigator.toMultiview,
                                  tooltip: i18n('multiview_title'),
                                  icon: const Icon(Remix.layout_grid_line),
                                ),
                              )
                            : const SizedBox.shrink(),
                      ),
                      Padding(
                        padding: const EdgeInsets.only(top: 0, bottom: 12, left: 12, right: 12),
                        child: IconButton(
                          onPressed: () => Get.toNamed(RoutePath.kToolbox),
                          icon: const Icon(Remix.link),
                        ),
                      ),
                      Padding(
                        padding: const EdgeInsets.only(top: 0, bottom: 12, left: 12, right: 12),
                        child: IconButton(
                          onPressed: () => Get.toNamed(RoutePath.kSearch),
                          icon: const Icon(CustomIcons.search),
                        ),
                      ),
                      if (showRecord)
                        Padding(
                          padding: const EdgeInsets.only(top: 0, bottom: 12, left: 12, right: 12),
                          child: IconButton(
                            onPressed: () => Get.toNamed(RoutePath.kRecordPage),
                            icon: const Icon(Remix.download_2_line),
                          ),
                        ),
                    ],
                  ),
                  destinations: destinations,
                  selectedIndex: activeSelectedIndex,
                  onDestinationSelected: (int virtualIndex) {
                    if (virtualIndex >= 0 && virtualIndex < virtualToRealMap.length) {
                      onDestinationSelected(virtualToRealMap[virtualIndex]);
                    }
                  },
                ),
                const VerticalDivider(width: 1),
                Expanded(
                  child: destinations.isEmpty
                      ? AppStatusView(
                          type: AppStatusType.empty,
                          icon: Remix.menu_2_fill,
                          title: i18n('no_menu_title'),
                          subtitle: i18n('no_menu_subtitle'),
                        )
                      : body,
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}
