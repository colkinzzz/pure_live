/// High-speed network classification and tunnel recovery backoff for SA8295.
///
/// Zeekr SA8295 5G T-Box traffic arrives over `ConnectivityResult.ethernet`,
/// which must be treated identically to Wi-Fi rather than cellular.
abstract final class CarNetworkPolicy {
  static bool isHighSpeed({
    required bool hasWifi,
    required bool hasEthernet,
  }) => hasWifi || hasEthernet;

  static bool shouldUseCellularQuality({
    required bool hasWifi,
    required bool hasEthernet,
    required bool hasMobile,
  }) => !isHighSpeed(hasWifi: hasWifi, hasEthernet: hasEthernet) && hasMobile;
}

class CarRecoveryBudget {
  CarRecoveryBudget({
    List<Duration>? backoffSchedule,
    this.stallWatchdogTimeout = const Duration(seconds: 15),
  }) : backoffSchedule = backoffSchedule ??
           const <Duration>[
             Duration(seconds: 1),
             Duration(seconds: 2),
             Duration(seconds: 4),
             Duration(seconds: 8),
           ];

  final List<Duration> backoffSchedule;
  final Duration stallWatchdogTimeout;

  int _attempt = 0;

  int get attemptCount => _attempt;

  Duration nextDelay() {
    final index = _attempt < backoffSchedule.length ? _attempt : backoffSchedule.length - 1;
    _attempt++;
    return backoffSchedule[index];
  }

  void reset() {
    _attempt = 0;
  }
}
