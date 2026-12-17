#!/usr/bin/env node
// sync android local: copia www e escreve config/plugins (arquivos gradle ja versionados)
const fs = require('fs');
const path = require('path');
const dest = 'android/app/src/main/assets';
fs.rmSync(path.join(dest, 'public'), { recursive: true, force: true });
fs.cpSync('www', path.join(dest, 'public'), { recursive: true, filter: (src) => !/(^|\/)ci-artifacts(\/|$)/.test(src) && !/(^|\/)android-app(\/|$)/.test(src) });
fs.writeFileSync(path.join(dest, 'public/cordova.js'), '');
fs.writeFileSync(path.join(dest, 'public/cordova_plugins.js'), '');
fs.copyFileSync('capacitor.config.json', path.join(dest, 'capacitor.config.json'));
const plugins = [
  ['@capacitor/app','com.capacitorjs.plugins.app.AppPlugin'],
  ['@capacitor/camera','com.capacitorjs.plugins.camera.CameraPlugin'],
  ['@capacitor/geolocation','com.capacitorjs.plugins.geolocation.GeolocationPlugin'],
  ['@capacitor/haptics','com.capacitorjs.plugins.haptics.HapticsPlugin'],
  ['@capacitor/push-notifications','com.capacitorjs.plugins.pushnotifications.PushNotificationsPlugin'],
  ['@capacitor/splash-screen','com.capacitorjs.plugins.splashscreen.SplashScreenPlugin'],
  ['@capacitor/status-bar','com.capacitorjs.plugins.statusbar.StatusBarPlugin']
].map(([pkg, classpath]) => ({ pkg, classpath }));
fs.writeFileSync(path.join(dest, 'capacitor.plugins.json'), JSON.stringify(plugins, null, '\t'));
console.log('sync android ok');
