chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.create({ id: "send-link", title: "Download with Download Manager", contexts: ["link"] });
});

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === "clear-status-badge") chrome.action.setBadgeText({ text: "" });
});

chrome.contextMenus.onClicked.addListener((info) => {
  if (info.menuItemId !== "send-link" || !info.linkUrl) return;
  chrome.runtime.sendNativeMessage("com.downloader.link_intake", { url: info.linkUrl }, (reply) => {
    const failed = chrome.runtime.lastError || !reply || !reply.ok;
    chrome.action.setBadgeText({ text: failed ? "!" : "OK" });
    chrome.action.setTitle({ title: failed ? "Could not queue link. Check the native host setup." : "Link queued" });
    chrome.alarms.create("clear-status-badge", { delayInMinutes: 0.08 });
  });
});
