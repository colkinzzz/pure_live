import 'dart:io';

import 'package:flutter/services.dart';
import 'package:pure_live/core/car/car_config.dart';
import 'package:pure_live/core/car/car_window_state.dart';
import 'package:pure_live/get/get.dart';

/// Bridges the native `com.mystyle.purelive/car_window` channel into reactive state.
class CarWindowService {
  CarWindowService._() {
    _channel.setMethodCallHandler(_handleNativeCall);
  }

  static final CarWindowService instance = CarWindowService._();

  static const MethodChannel _channel = MethodChannel('com.mystyle.purelive/car_window');

  final Rx<CarWindowState> state = CarWindowState.unsupported().obs;
  bool _viewportConfigured = false;

  Future<void> _handleNativeCall(MethodCall call) async {
    if (call.method != 'onWindowStateChanged') return;
    final raw = call.arguments;
    if (raw is Map) {
      state.value = CarWindowState.fromMap(raw);
    }
  }

  Future<void> configureViewport() async {
    if (!CarConfig.isCar || !Platform.isAndroid || _viewportConfigured) return;
    try {
      await _channel.invokeMethod<void>('configureViewport');
      _viewportConfigured = true;
      await refreshWindowState();
    } on PlatformException {
      // Host doesn't expose car_window; remain safely in unsupported state.
    } on MissingPluginException {
      // Tests or unsupported embedders.
    }
  }

  Future<CarWindowState> refreshWindowState() async {
    if (!CarConfig.isCar || !Platform.isAndroid) {
      return state.value;
    }
    try {
      final raw = await _channel.invokeMapMethod<Object?, Object?>('getWindowState');
      if (raw != null) {
        final next = CarWindowState.fromMap(raw);
        state.value = next;
        return next;
      }
    } on PlatformException {
      // Keep last known safe state.
    } on MissingPluginException {
      // Keep unsupported state in unit/widget tests.
    }
    return state.value;
  }
}
