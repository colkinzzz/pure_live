/// Compile-time and baseline constants for Zeekr SA8295 car builds.
abstract final class CarConfig {
  static const bool isCar = bool.fromEnvironment('PURELIVE_CAR', defaultValue: false);

  static const double defaultUiScale = 1.20;
  static const double minUiScale = 1.00;
  static const double maxUiScale = 1.60;

  static const double minTouchTarget = 48.0;
  static const double carControlBarHeight = 64.0;
  static const double carQrSize = 256.0;

  static const int decodedImageCacheBytes = 180 * 1024 * 1024;
  static const int decodedImageCacheCount = 300;

  static const double carDuckVolumeFactor = 0.35;

  static double clampUiScale(double value) {
    if (!value.isFinite) return defaultUiScale;
    return value.clamp(minUiScale, maxUiScale).toDouble();
  }
}
