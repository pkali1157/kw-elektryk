(function () {
  if (!window.KWNative || window.__kwNativeBiometricInstalled) return;
  window.__kwNativeBiometricInstalled = true;
  let pendingUser = '';
  try {
    if (typeof db !== 'undefined' && Array.isArray(db.users)) {
      let changed = false;
      db.users.forEach(function (u) {
        if (!u.visitor && KWNative.hasSession(u.id) && !u.biometricCredential) {
          u.biometricCredential = 'native'; changed = true;
        }
      });
      if (changed && typeof cache === 'function') cache();
      if (!current && typeof login === 'function') login();
    }
  } catch (_) {}

  window.enableBiometric = function () {
    const u = user();
    if (!KWNative.isAvailable()) {
      alert('Najpierw skonfiguruj odcisk palca, twarz lub blokadę ekranu w ustawieniach telefonu.'); return;
    }
    pendingUser = u.id; KWNative.authenticate('enable');
  };
  window.biometricLogin = function (id) {
    const error = document.querySelector('#pinError');
    if (!KWNative.hasSession(id)) {
      if (error) error.textContent = 'Sesja biometryczna wygasła. Zaloguj się PIN-em i ponownie włącz biometrię.'; return;
    }
    pendingUser = id; KWNative.authenticate('login');
  };
  window.disableBiometric = function () {
    if (!confirm('Wyłączyć logowanie biometryczne na tym urządzeniu?')) return;
    const id = current; KWNative.clearSession(id); delete user().biometricCredential; cache(); openProfileSettings();
  };
  window.kwNativeBiometricResult = async function (action, success, message) {
    if (!success) {
      const error = document.querySelector('#pinError');
      if (error) error.textContent = message || 'Nie udało się potwierdzić tożsamości.';
      else alert(message || 'Nie udało się potwierdzić tożsamości.');
      return;
    }
    if (action === 'enable') {
      if (!pendingUser || !apiToken) { alert('Zaloguj się ponownie PIN-em, a następnie włącz biometrię.'); return; }
      KWNative.saveSession(pendingUser, apiToken); user().biometricCredential = 'native'; cache(); openProfileSettings();
      alert('Logowanie biometryczne zostało włączone na tym urządzeniu.'); return;
    }
    if (action === 'login') {
      apiToken = KWNative.getSession(pendingUser) || ''; sessionStorage.setItem('kwl-token', apiToken);
      if (!apiToken || !await refreshState()) {
        KWNative.clearSession(pendingUser);
        const error = document.querySelector('#pinError');
        if (error) error.textContent = 'Sesja biometryczna wygasła. Zaloguj się PIN-em.'; return;
      }
      completeLogin(pendingUser);
    }
  };
})();
