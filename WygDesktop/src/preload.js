'use strict';
const { contextBridge, ipcRenderer } = require('electron');

async function call(name, ...args) {
  const r = await ipcRenderer.invoke(name, ...args);
  if (!r.ok) throw new Error(r.error);
  return r.value;
}

const api = {};
for (const name of ['app:info', 'net:setUserAgent', 'net:text', 'net:json', 'm3u:load', 'hdhr:discover', 'hdhr:describe',
  'hdhr:lineup', 'epg:ensure', 'epg:status', 'epg:query', 'stream:probe', 'stream:start', 'stream:stop', 'stream:log', 'stream:check',
  'shell:open', 'win:fullscreen', 'win:quit', 'ext:play', 'ext:pick', 'file:save', 'file:open', 'online:create', 'online:save', 'online:load', 'online:remove', 'update:check', 'update:install']) {
  const [a, b] = name.split(':');
  (api[a] ||= {})[b] = (...args) => call(name, ...args);
}
// The Mac build is called WygTV-Mac; Windows and Ubuntu builds are WygDesktop.
api.brand = process.platform === 'darwin' ? 'WygTV-Mac' : 'WygDesktop';
api.platform = process.platform;
api.onUpdateProgress = (fn) => ipcRenderer.on('update:progress', (_e, p) => fn(p));

contextBridge.exposeInMainWorld('wyg', api);
