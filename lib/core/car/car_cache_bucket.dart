/// Fixed decode-width buckets so full-screen ↔ right-split transitions reuse
/// cached decoded cover textures instead of re-decoding every visible card.
abstract final class CarCacheBucket {
  static const List<int> widths = <int>[120, 240, 360, 480, 640, 960, 1280];

  static int snap(num logicalOrPixelWidth) {
    if (!logicalOrPixelWidth.isFinite || logicalOrPixelWidth <= 0) {
      return widths.first;
    }
    for (final bucket in widths) {
      if (logicalOrPixelWidth <= bucket) return bucket;
    }
    return widths.last;
  }
}
