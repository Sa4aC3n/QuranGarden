import publicConfiguration from "./public-config.mjs";
import { createAccountClient, inspectPublicConfiguration } from "./account-client.mjs";

const words = {
  ar: {
    skip: "انتقل إلى المحتوى", brand: "روضة القرآن: حفظ ومراجعة", eyebrow: "إدارة حساب وليّ الأمر",
    title: "حذف حساب روضة القرآن: حفظ ومراجعة",
    intro: "يمكنك حذف حساب المزامنة والنسخة العائلية المشفّرة المحفوظة في السحابة. لا تحتاج إلى تثبيت التطبيق لاستخدام هذه الصفحة.",
    scopeTitle: "ما الذي يُحذف؟",
    scopeCloud: "حساب وليّ الأمر في خدمة المزامنة، وبيانات تسجيل الدخول وجلساته، والنسخة العائلية المشفّرة المرتبطة به.",
    scopePermanent: "لا يمكن استعادة الحساب أو النسخة السحابية من هذه الصفحة بعد نجاح الحذف.",
    localTitle: "بيانات الهاتف والملفات المحلية",
    localScope: "تبقى ملفات الأطفال والتقدّم والتلاوات المحمّلة داخل التطبيق على كل جهاز، وكذلك أي نسخ احتياطية صدّرتها إلى ملفات. لحذف بيانات جهاز أندرويد: الإعدادات ← التطبيقات ← روضة القرآن: حفظ ومراجعة ← التخزين ← محو البيانات. احذف النسخ المصدّرة بنفسك من مكان حفظها.",
    retention: "الحذف يزيل الحساب والنسخة السحابية من قاعدة الخدمة النشطة. قد تخضع نسخ البنية التحتية وسجلات الأمان لسياسة الاحتفاظ الخاصة بمزوّد الاستضافة؛ يجب على الناشر توثيقها في سياسة الخصوصية المنشورة.",
    loginTitle: "١. سجّل دخول وليّ الأمر",
    loginHelp: "استخدم البريد وكلمة مرور حساب المزامنة، وليس رمز وليّ الأمر داخل التطبيق.",
    loginLegend: "بيانات تسجيل دخول وليّ الأمر", email: "البريد الإلكتروني", password: "كلمة مرور الحساب", loginButton: "تسجيل الدخول",
    sessionHelp: "الجلسة مؤقتة لهذه الصفحة. لا تحفظ الصفحة كلمة المرور أو الجلسة في ملفات المتصفح، وتُمسح من الصفحة عند إخفائها أو مغادرتها. قد يختار مدير كلمات المرور في متصفحك حفظ ما تكتبه.",
    deleteTitle: "٢. أكّد الحذف النهائي", signedAccount: "حساب وليّ الأمر", familyLabel: "معرّف النسخة العائلية السحابية",
    noFamily: "لا توجد نسخة عائلية سحابية لهذا الحساب. سيُحذف حساب تسجيل الدخول وجلساته فقط؛ بيانات الأجهزة تبقى محلية.",
    noFamilyLabel: "لا توجد نسخة سحابية", deleteLegend: "تأكيد حذف الحساب والنسخة السحابية",
    intentLabel: "اكتب «حذف» لتأكيد رغبتك في حذف الحساب",
    intentHelp: "هذه عملية نهائية. لا تستمر إذا كنت تريد فقط تسجيل الخروج أو إيقاف المزامنة.",
    familyConfirmLabel: "اكتب معرّف النسخة العائلية الظاهر أعلاه كاملًا",
    familyHelp: "نتحقق مرة أخرى من أن هذه النسخة ما زالت مرتبطة بالحساب قبل الحذف.",
    acknowledge: "أفهم أن الحساب والنسخة السحابية سيُحذفان، وأن عليّ حذف بيانات الأجهزة والملفات المحلية بشكل منفصل.",
    deleteButton: "احذف الحساب والنسخة السحابية نهائيًا", signout: "تسجيل الخروج من هذه الصفحة", privacy: "الخصوصية", footer: "روضة القرآن: حفظ ومراجعة · صفحة مخصّصة لوليّ الأمر",
    SETUP_PENDING: "إعداد خدمة الحذف لم يكتمل بعد. تسجيل الدخول والحذف غير متاحين حاليًا.",
    INVALID_CONFIGURATION: "إعداد خدمة الحذف غير صالح. تسجيل الدخول والحذف غير متاحين حاليًا.",
    READY: "سجّل دخول وليّ الأمر لعرض النسخة السحابية المرتبطة بالحساب قبل تأكيد الحذف.",
    SIGNING_IN: "جارٍ تسجيل الدخول والتحقق من النسخة المرتبطة بالحساب…",
    SIGNED_IN: "تم تسجيل الدخول والتحقق من الحساب. راجع نطاق الحذف ثم أدخل التأكيد أدناه.",
    DELETING: "جارٍ التحقق مرة أخرى وإرسال طلب الحذف. لا تغلق الصفحة حتى تظهر النتيجة.",
    DELETED: "أكدت الخدمة حذف الحساب والنسخة السحابية المرتبطة به. بيانات الهاتف والتلاوات والنسخ المصدّرة تبقى حتى تحذفها محليًا.",
    SIGNING_OUT: "مُسحت بيانات الجلسة من الصفحة. جارٍ طلب إنهاء جلسة المتصفح في الخدمة…",
    SIGNED_OUT: "تم تسجيل الخروج من هذه الصفحة وإنهاء جلسة المتصفح في الخدمة.",
    SIGNOUT_UNCONFIRMED: "مُسحت بيانات الجلسة من الصفحة، لكن لم نتمكن من تأكيد إنهائها في الخدمة. يتطلب استخدام الصفحة تسجيل الدخول من جديد.",
    SESSION_CLEARED: "مُسحت بيانات الجلسة لحماية الحساب. سجّل الدخول من جديد إذا كنت تريد متابعة الحذف.",
    LOGIN_REQUIRED: "انتهت الجلسة أو مُسحت. سجّل الدخول من جديد.",
    REQUEST_REJECTED: "لم تقبل الخدمة الطلب. تأكد من بيانات تسجيل الدخول وتأكيد البريد، ثم جرّب تسجيل الدخول من جديد.",
    NETWORK_ERROR: "تعذر الاتصال بالخدمة. مُسحت بيانات الصفحة؛ تحقق من الاتصال ثم سجّل الدخول من جديد.",
    INVALID_RESPONSE: "لم نحصل على رد صالح من الخدمة. مُسحت بيانات الصفحة ولم نؤكد أي حذف.",
    INVALID_CREDENTIAL_INPUT: "أدخل بريد حساب وليّ الأمر وكلمة مروره ثم حاول مجددًا.",
    CONFIRMATION_REQUIRED: "أدخل كلمة التأكيد ومعرّف النسخة العائلية كما يظهر، وحدّد مربع الموافقة على نطاق الحذف.",
    FAMILY_CHANGED: "تغيّرت النسخة المرتبطة بالحساب منذ تسجيل الدخول. لم نرسل طلب الحذف؛ سجّل الدخول من جديد وراجع النسخة الحالية.",
    DELETE_OUTCOME_UNKNOWN: "لم نتمكن من تأكيد نتيجة طلب الحذف. قد تكون الخدمة نفّذته بالفعل. لا نفترض نجاحه أو نعيده تلقائيًا؛ حاول تسجيل الدخول من جديد للتحقق من بقاء الحساب.",
    OPERATION_BUSY: "هناك طلب قيد التنفيذ. انتظر ظهور نتيجته.",
  },
  en: {
    skip: "Skip to content", brand: "Quran Garden: Memorize & Review", eyebrow: "Parent account management", title: "Delete your Quran Garden: Memorize & Review account",
    intro: "Delete your sync account and its encrypted family backup in the cloud. You do not need the Android app installed to use this page.",
    scopeTitle: "What will be deleted?",
    scopeCloud: "Your parent sync account, its authentication records and sessions, and its associated encrypted family backup.",
    scopePermanent: "This page cannot recover the account or cloud backup after deletion succeeds.",
    localTitle: "Phone data and local files",
    localScope: "Child profiles, progress and downloaded recitations on each device remain, along with any backups you exported to files. To erase Android app data: Settings → Apps → Quran Garden: Memorize & Review → Storage → Clear data. Delete exported backup files separately from wherever you saved them.",
    retention: "Deletion removes the account and cloud backup from the active service database. Infrastructure backups and security logs may be subject to the hosting provider's retention policy; the publisher must document this in the published privacy policy.",
    loginTitle: "1. Sign in as the parent",
    loginHelp: "Use your sync account email and password, rather than the app's parent PIN.",
    loginLegend: "Parent sign-in credentials", email: "Email address", password: "Account password", loginButton: "Sign in",
    sessionHelp: "This page uses a temporary session. It does not save your password or session to browser storage, and clears them from the page when it is hidden or left. Your browser's password manager may independently offer to save what you enter.",
    deleteTitle: "2. Confirm permanent deletion", signedAccount: "Parent account", familyLabel: "Cloud family backup ID",
    noFamily: "This account has no cloud family backup. Only the authentication account and its sessions will be deleted; device data remains local.",
    noFamilyLabel: "No cloud backup", deleteLegend: "Confirm account and cloud backup deletion",
    intentLabel: "Type DELETE to confirm that you want to delete the account",
    intentHelp: "This is permanent. Do not continue if you only want to sign out or disable sync.",
    familyConfirmLabel: "Type the entire family backup ID shown above",
    familyHelp: "We check that this same family backup still belongs to the account immediately before deletion.",
    acknowledge: "I understand that the account and cloud backup will be deleted, and that I must erase device data and local files separately.",
    deleteButton: "Permanently delete account and cloud backup", signout: "Sign out of this page", privacy: "Privacy", footer: "Quran Garden: Memorize & Review · For parents",
    SETUP_PENDING: "The deletion service has not been set up yet. Sign-in and deletion are currently unavailable.",
    INVALID_CONFIGURATION: "The deletion service configuration is invalid. Sign-in and deletion are currently unavailable.",
    READY: "Sign in as the parent to view the account's cloud backup before confirming deletion.",
    SIGNING_IN: "Signing in and checking the account's family backup…",
    SIGNED_IN: "Signed in and account checked. Review the deletion scope, then enter your confirmation below.",
    DELETING: "Checking again and sending the deletion request. Keep this page open until the result appears.",
    DELETED: "The service confirmed deletion of the account and its associated cloud backup. Phone data, downloaded recitations and exported backups remain until you erase them locally.",
    SIGNING_OUT: "Session data has been cleared from the page. Asking the service to end this browser session…",
    SIGNED_OUT: "Signed out of this page and ended this browser session in the service.",
    SIGNOUT_UNCONFIRMED: "Session data was cleared from the page, but we could not confirm that the service ended it. Signing in again is required to use this page.",
    SESSION_CLEARED: "Session data was cleared to protect the account. Sign in again if you wish to continue deletion.",
    LOGIN_REQUIRED: "The session expired or was cleared. Please sign in again.",
    REQUEST_REJECTED: "The service did not accept the request. Check your credentials and email confirmation, then sign in again.",
    NETWORK_ERROR: "Could not connect to the service. Page data was cleared; check your connection, then sign in again.",
    INVALID_RESPONSE: "The service did not return a valid response. Page data was cleared and we have not confirmed any deletion.",
    INVALID_CREDENTIAL_INPUT: "Enter the parent account's email and password, then try again.",
    CONFIRMATION_REQUIRED: "Enter the confirmation word and the family ID as shown, and acknowledge the deletion scope.",
    FAMILY_CHANGED: "The account's family backup changed since sign-in. No deletion request was sent. Sign in again and review the current backup.",
    DELETE_OUTCOME_UNKNOWN: "We could not confirm the deletion result. The service may already have completed it. We do not assume success or retry automatically; try signing in again to check whether the account remains.",
    OPERATION_BUSY: "A request is already in progress. Wait for its result.",
  },
};

const byId = (id) => document.getElementById(id);
const config = inspectPublicConfiguration(publicConfiguration);
const client = config.status === "ready" ? createAccountClient(publicConfiguration) : null;
let language = "ar";
let statusCode = config.status === "ready" ? "READY" : config.status === "pending" ? "SETUP_PENDING" : "INVALID_CONFIGURATION";
let statusState = config.status === "ready" ? "ready" : "pending";
let operationEpoch = 0;
let busy = false;
let deleting = false;
let expiryTimer = null;

function clearFields() {
  for (const id of ["email", "password", "delete-intent", "family-confirm"]) byId(id).value = "";
  byId("acknowledge").checked = false;
  byId("account-email").textContent = "";
  byId("account-family").textContent = "";
  clearTimeout(expiryTimer);
  expiryTimer = null;
}

function updateConfirmation() {
  const view = client?.view();
  byId("delete-button").disabled = busy || !view ||
    byId("delete-intent").value.trim() !== (language === "ar" ? "حذف" : "DELETE") ||
    (view.familyId !== null && byId("family-confirm").value.trim().toLowerCase() !== view.familyId) ||
    !byId("acknowledge").checked;
}

function render() {
  document.documentElement.lang = language;
  document.documentElement.dir = language === "ar" ? "rtl" : "ltr";
  document.title = `${words[language].title} — ${words[language].brand}`;
  for (const element of document.querySelectorAll("[data-i18n]")) element.textContent = words[language][element.dataset.i18n];
  for (const locale of ["ar", "en"]) byId(`language-${locale}`).setAttribute("aria-pressed", String(locale === language));
  const status = byId("status");
  status.textContent = words[language][statusCode] || words[language].INVALID_RESPONSE;
  status.dataset.state = statusState;
  status.setAttribute("role", statusState === "error" ? "alert" : "status");
  const view = client?.view();
  byId("login-section").hidden = Boolean(view) || statusCode === "DELETED";
  byId("delete-section").hidden = !view;
  byId("login-fields").disabled = !client || busy || Boolean(view);
  byId("delete-fields").disabled = busy || !view;
  byId("login-section").setAttribute("aria-busy", String(busy && !view));
  byId("delete-section").setAttribute("aria-busy", String(busy && Boolean(view)));
  if (view) {
    byId("account-email").textContent = view.email;
    byId("account-family").textContent = view.familyId || words[language].noFamilyLabel;
    byId("account-family").dir = view.familyId ? "ltr" : (language === "ar" ? "rtl" : "ltr");
    byId("family-confirmation").hidden = view.familyId === null;
    byId("family-confirm").required = view.familyId !== null;
    byId("no-family-note").hidden = view.familyId !== null;
  }
  updateConfirmation();
}

function setStatus(code, state, focus = false) {
  statusCode = Object.hasOwn(words[language], code) ? code : "INVALID_RESPONSE";
  statusState = state;
  render();
  if (focus) byId("status").focus();
}

function hidePrivatePage() {
  const outcomeUncertain = deleting;
  const hadSessionOrRequest = expiryTimer !== null || Boolean(client?.view()) || busy;
  operationEpoch += 1;
  client?.clear({ keepalive: true });
  clearFields();
  busy = false;
  deleting = false;
  if (hadSessionOrRequest) setStatus(outcomeUncertain ? "DELETE_OUTCOME_UNKNOWN" : "SESSION_CLEARED", outcomeUncertain ? "error" : "ready");
  else render();
}

for (const locale of ["ar", "en"]) byId(`language-${locale}`).addEventListener("click", () => {
  language = locale;
  byId("delete-intent").value = "";
  byId("family-confirm").value = "";
  byId("acknowledge").checked = false;
  render();
});

byId("login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!client || busy || !byId("login-form").reportValidity()) return;
  const epoch = ++operationEpoch;
  let email = byId("email").value.trim();
  let password = byId("password").value;
  byId("password").value = "";
  busy = true;
  setStatus("SIGNING_IN", "busy");
  try {
    const pending = client.signIn(email, password);
    password = "";
    const view = await pending;
    if (epoch !== operationEpoch) return;
    clearFields();
    busy = false;
    setStatus("SIGNED_IN", "ready", true);
    expiryTimer = setTimeout(() => hidePrivatePage(), Math.max(0, view.expiresAt - Date.now()));
  } catch (error) {
    if (epoch !== operationEpoch) return;
    client.clear();
    clearFields();
    busy = false;
    setStatus(error.code, "error", true);
  } finally {
    email = "";
    password = "";
  }
});

for (const id of ["delete-intent", "family-confirm", "acknowledge"]) byId(id).addEventListener("input", updateConfirmation);

byId("delete-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!client || busy || byId("delete-button").disabled || !byId("delete-form").reportValidity()) return;
  const view = client.view();
  if (!view) return;
  const epoch = ++operationEpoch;
  busy = true;
  deleting = true;
  const confirmation = {
    intent: byId("delete-intent").value,
    familyId: view.familyId === null ? null : byId("family-confirm").value,
    acknowledged: byId("acknowledge").checked,
  };
  byId("delete-intent").value = "";
  byId("family-confirm").value = "";
  byId("acknowledge").checked = false;
  setStatus("DELETING", "busy");
  try {
    await client.deleteAccount(confirmation);
    if (epoch !== operationEpoch) return;
    clearFields();
    busy = false;
    deleting = false;
    setStatus("DELETED", "success", true);
  } catch (error) {
    if (epoch !== operationEpoch) return;
    client.clear();
    clearFields();
    busy = false;
    deleting = false;
    setStatus(error.code, "error", true);
  } finally {
    confirmation.intent = "";
    confirmation.familyId = null;
    confirmation.acknowledged = false;
  }
});

byId("signout-button").addEventListener("click", async () => {
  if (!client || busy) return;
  const epoch = ++operationEpoch;
  busy = true;
  const pending = client.signOut();
  clearFields();
  setStatus("SIGNING_OUT", "busy");
  const result = await pending;
  if (epoch !== operationEpoch) return;
  busy = false;
  setStatus(result.serverRevoked ? "SIGNED_OUT" : "SIGNOUT_UNCONFIRMED", result.serverRevoked ? "ready" : "error", true);
});

document.addEventListener("visibilitychange", () => { if (document.hidden) hidePrivatePage(); });
window.addEventListener("pagehide", hidePrivatePage);
window.addEventListener("pageshow", (event) => { if (event.persisted) hidePrivatePage(); });
render();
