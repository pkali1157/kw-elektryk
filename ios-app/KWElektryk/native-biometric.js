(function () {
  if (!window.webkit?.messageHandlers?.biometric || window.__kwIOSBiometricInstalled) return;
  window.__kwIOSBiometricInstalled = true;
  let pendingUser = '';
  const native = window.webkit.messageHandlers.biometric;
  try { native.postMessage({action:'status', users: db.users.filter(u => !u.visitor).map(u => u.id)}); } catch (_) {}
  window.enableBiometric = function () {
    const u = user(); pendingUser = u.id;
    native.postMessage({action:'enable', userId:u.id, token:apiToken});
  };
  window.biometricLogin = function (id) { pendingUser = id; native.postMessage({action:'login', userId:id}); };
  window.disableBiometric = function () {
    if (!confirm('Wyłączyć logowanie biometryczne na tym urządzeniu?')) return;
    native.postMessage({action:'disable', userId:current}); delete user().biometricCredential; cache(); openProfileSettings();
  };
  window.kwIOSBiometricResult = async function (result) {
    if (result.action === 'status') {
      (result.payload || []).forEach(id => { const u=db.users.find(x=>x.id===id); if(u)u.biometricCredential='native'; }); cache(); if(!current)login(); return;
    }
    if (!result.success) { const e=document.querySelector('#pinError'); if(e)e.textContent=result.payload; else alert(result.payload); return; }
    if (result.action === 'enable') { user().biometricCredential='native'; cache(); openProfileSettings(); alert('Logowanie Face ID lub Touch ID zostało włączone.'); return; }
    if (result.action === 'login') {
      apiToken=result.payload||''; sessionStorage.setItem('kwl-token',apiToken);
      if(!apiToken||!await refreshState()){ const e=document.querySelector('#pinError'); if(e)e.textContent='Sesja wygasła. Zaloguj się PIN-em.'; return; }
      completeLogin(pendingUser);
    }
  };
})();
