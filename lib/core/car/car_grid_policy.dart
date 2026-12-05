/// Responsive grid & navigation breakpoints tuned for 2560x1600 @ 160dpi
/// full-screen and 1696x1600 right split-screen under car UI scaling.
abstract final class CarGridPolicy {
  static const double extendedSideNavMinWidth = 1550.0;

  static int roomCrossAxisCount(double viewportWidth) {
    if (viewportWidth >= 1500) return 4;
    if (viewportWidth >= 960) return 3;
    return 2;
  }

  static int areaCrossAxisCount(double viewportWidth) {
    if (viewportWidth >= 1500) return 6;
    if (viewportWidth >= 1100) return 5;
    if (viewportWidth >= 760) return 4;
    return 3;
  }

  static bool shouldExtendSideNav({
    required double viewportWidth,
    required bool isSplit,
  }) => !isSplit && viewportWidth >= extendedSideNavMinWidth;

  static double liveRoomPanelWidth(double viewportWidth) {
    if (viewportWidth >= 1550) {
      return (viewportWidth * 0.24).clamp(360.0, 440.0).toDouble();
    }
    return (viewportWidth * 0.28).clamp(300.0, 360.0).toDouble();
  }
}
