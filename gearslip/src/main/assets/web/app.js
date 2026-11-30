(function () {
  'use strict';

  var state = null;
  var nonce = '';
  var lastInput = 'No touch, key or rotate events yet.';
  var $ = function (id) { return document.getElementById(id); };

  function set(id, value) { $(id).textContent = value == null || value === '' ? '—' : String(value); }
  function ms(value) {
    if (!value) return '—';
    var total = Math.round(value / 1000);
    return Math.floor(total / 60) + ':' + String(total % 60).padStart(2, '0');
  }

  function render() {
    var s = state || {};
    var session = s.session || {};
    var frame = s.frame || {};
    var insets = s.insets || {};
    var media = s.media || {};
    var car = s.carData || {};
    var vehicle = s.vehicleModel || {};

    set('phase', session.phase || '—');
    set('stuck', session.stuckOn || 'no');
    set('frame', frame.width ? frame.width + 'x' + frame.height + ' @ ' + frame.frameRate +
      'fps, ' + frame.densityDpi + 'dpi' + (frame.wireless ? ' (wireless)' : '') : '—');
    set('insets', typeof insets.top === 'number'
      ? insets.top + '/' + insets.bottom + '/' + insets.left + '/' + insets.right
      : '—');
    set('night', s.night ? 'yes' : 'no');

    set('track', media.title || (media.source ? 'Track unknown' : 'Nothing playing'));
    set('media-detail', [media.artist, media.album].filter(Boolean).join(' — ') || '—');
    set('media-state', media.state || '—');
    set('media-position', ms(media.positionMs) + ' / ' + ms(media.durationMs));
    set('media-queue', (media.queue ? media.queue.length : 0) + ' tracks' +
      (media.activeIndex >= 0 ? ', active ' + (media.activeIndex + 1) : ''));

    set('vehicle-name', vehicle.name || s.vehicle || 'Unknown car');
    set('speed', car.speedMps == null ? '—' : (car.speedMps * 3.6).toFixed(0) + ' km/h');
    set('fuel', car.fuelPercent == null ? '—' : car.fuelPercent + '%');
    set('range', car.rangeKm == null ? '—' : car.rangeKm + ' km');
    set('compass', car.compassDegrees == null ? '—' : car.compassDegrees.toFixed(0) + '°');
    set('location', car.location ? 'received' : '—');
  }

  function command(name, fields) {
    var message = Object.assign({ name: name, nonce: nonce }, fields || {});
    if (window.GearslipBridge) {
      window.GearslipBridge.submitCommand(JSON.stringify(message));
    }
  }

  window.gearslipOnSession = function (json) {
    var info = JSON.parse(json);
    $('session-info').textContent = 'contract v' + info.version + ' · generation ' + info.generation;
    // The native bridge withholds live state and commands until the page echoes both.
    nonce = info.nonce || '';
    if (window.GearslipBridge && typeof info.version === 'number') {
      window.GearslipBridge.reportVersion(JSON.stringify({ version: info.version, nonce: nonce }));
      // Keep the core's key away from the page; the native side accepts only after the handshake.
      window.GearslipBridge.declareKeyMap(JSON.stringify({
        bindings: { 4: 'CORE' },
        nonce: nonce,
      }));
    }
  };

  window.gearslipOnState = function (json) {
    state = JSON.parse(json).snapshot;
    render();
  };

  window.gearslipOnInput = function (json) {
    var event = JSON.parse(json);
    lastInput = JSON.stringify(event);
    $('input-log').textContent = lastInput;
  };

  Array.prototype.forEach.call(document.querySelectorAll('.tab'), function (tab) {
    tab.addEventListener('click', function () {
      Array.prototype.forEach.call(document.querySelectorAll('.tab'), function (other) {
        other.classList.toggle('active', other === tab);
      });
      Array.prototype.forEach.call(document.querySelectorAll('.page'), function (page) {
        page.classList.toggle('active', page.id === tab.dataset.page);
      });
    });
  });

  Array.prototype.forEach.call(document.querySelectorAll('[data-command]'), function (button) {
    button.addEventListener('click', function () {
      var name = button.dataset.command;
      if (name === 'sendKey') {
        command(name, { keyCode: Number(button.dataset.key), down: true, longPress: false });
      } else if (name === 'setAudioTransport') {
        command(name, { pipe: button.dataset.pipe === 'true' });
      } else if (name === 'requestFocus') {
        command(name, { projected: button.dataset.projected === 'true' });
      } else {
        command(name);
      }
    });
  });

  render();
})();
