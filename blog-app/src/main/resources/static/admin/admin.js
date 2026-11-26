'use strict';

const ADMIN = '/api/v1/admin/';
const perPage = 12;
const sections = {
  articles: '文章', projects: '作品', tools: '工具', categories: '分类', media: '媒体', settings: '站点设置'
};
const statuses = {DRAFT: '草稿', PUBLISHED: '已定稿', OFFLINE: '已下线', READY: '就绪', UPLOADING: '上传中', DELETING: '删除中'};
const visibility = {PRIVATE: '私密', PUBLIC: '公开'};
const articleTypes = {TECH: '技术', LIFE: '生活', DIARY: '日记', PAGE: '独立页面'};
const stages = {DEVELOPING: '开发中', COMPLETED: '已完成', MAINTAINING: '维护中', ARCHIVED: '已归档'};
const $ = selector => document.querySelector(selector);
const loginView = $('#signin');
const workspace = $('#workspace');
const screen = $('#screen');
let identity = null;
let active = 'articles';
let edit = null;
let noticeTimer;
let allowedToLeave = false;

function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined && text !== null) node.textContent = text;
  if (className) node.className = className;
  return node;
}
function note(message, error = false) {
  const box = $('#notice');
  box.textContent = message;
  box.classList.toggle('error', error);
  clearTimeout(noticeTimer);
  noticeTimer = setTimeout(() => { box.textContent = ''; }, error ? 7500 : 3500);
}
function button(text, task, appearance = '') {
  const control = el('button', text, appearance);
  control.type = 'button';
  control.addEventListener('click', async () => {
    if (control.disabled) return;
    control.disabled = true;
    try { await task(); }
    catch (e) { note(e.message, true); }
    finally { control.disabled = false; }
  });
  return control;
}
function label(text, control, wide = false) {
  const wrapper = el('label', text, wide ? 'wide' : '');
  wrapper.append(control);
  return wrapper;
}
function heading(title, ...controls) {
  const bar = el('div', null, 'bar');
  const group = el('div', null, 'bar-actions');
  group.append(...controls);
  bar.append(el('h1', title), group);
  return bar;
}
function showLogin(message) {
  workspace.hidden = true;
  loginView.hidden = false;
  $('#account').hidden = true;
  $('#logout').hidden = true;
  $('#login-status').textContent = message || '';
  $('#login-form').elements.username.focus();
}
async function api(path, method = 'GET', payload) {
  const headers = {Accept: 'application/json'};
  if (method !== 'GET') headers['X-Blog-Request'] = '1';
  const multipart = payload instanceof FormData;
  if (payload !== undefined && !multipart) headers['Content-Type'] = 'application/json';
  let res;
  try {
    res = await fetch(ADMIN + path, {method, headers, credentials: 'same-origin', cache: 'no-store',
      body: payload === undefined ? undefined : multipart ? payload : JSON.stringify(payload)});
  } catch { throw new Error('无法连接服务器，请检查网络后重试。'); }
  const data = await res.json().catch(() => null);
  if (!res.ok || !data || data.code !== '0000') {
    if (res.status === 401 && path !== 'session') showLogin('登录已过期。重新登录后可继续编辑。');
    const error = new Error(data?.info || '请求失败（HTTP ' + res.status + '）');
    error.status = res.status;
    throw error;
  }
  return data.data;
}
function enter(profile) {
  const resume = identity && identity.id === profile.id && screen.childElementCount;
  identity = profile;
  $('#account').textContent = profile.nickname || profile.username;
  $('#account').hidden = false;
  $('#logout').hidden = false;
  loginView.hidden = true;
  workspace.hidden = false;
  if (resume) return;
  if (edit) clearTimeout(edit.timer);
  edit = null;
  navigate('articles');
}
$('#login-form').addEventListener('submit', async e => {
  e.preventDefault();
  const form = e.currentTarget, submit = form.querySelector('button');
  if (submit.disabled) return;
  submit.disabled = true;
  try {
    const profile = await api('session', 'POST', {username: form.elements.username.value, password: form.elements.password.value});
    form.reset();
    enter(profile);
  } catch (err) {
    $('#login-status').textContent = err.message;
    $('#login-status').classList.add('error');
  } finally { submit.disabled = false; }
});
function canLeave() {
  if (!edit) return true;
  if (edit.pending) { note('正在提交，请稍候。'); return false; }
  return !edit.dirty || window.confirm('有尚未保存的修改。放弃本页编辑并离开？');
}
function release() {
  if (edit) clearTimeout(edit.timer);
  edit = null;
}
$('#logout').addEventListener('click', async () => {
  if (!canLeave()) return;
  try {
    await api('session', 'DELETE');
    release();
    identity = null;
    screen.replaceChildren();
    showLogin('已退出登录。');
  } catch (e) { note(e.message, true); }
});
window.addEventListener('beforeunload', e => {
  if (!allowedToLeave && edit && (edit.dirty || edit.pending)) { e.preventDefault(); e.returnValue = ''; }
});
document.querySelectorAll('.mast a').forEach(anchor => anchor.addEventListener('click', e => {
  if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
  if (!canLeave()) { e.preventDefault(); return; }
  allowedToLeave = true;
  setTimeout(() => { allowedToLeave = false; }, 100);
}));
Object.entries(sections).forEach(([key, name]) => {
  const link = button(name, () => navigate(key));
  link.dataset.section = key;
  $('#sections').append(link);
});
function openBox(key) {
  if (!canLeave()) return null;
  release();
  active = key;
  document.querySelectorAll('[data-section]').forEach(control => {
    if (control.dataset.section === key) control.setAttribute('aria-current', 'page');
    else control.removeAttribute('aria-current');
  });
  const box = el('section');
  screen.replaceChildren(box);
  return box;
}
function row(title, description, ...controls) {
  const item = el('div', null, 'entry');
  const words = el('div');
  words.append(el('h2', title), el('div', description, 'meta'));
  const actions = el('div', null, 'bar-actions');
  actions.append(...controls);
  item.append(words, actions);
  return item;
}
function pager(data, current, go) {
  const pages = Math.max(1, Math.ceil(data.total / perPage));
  const foot = el('div', null, 'pager');
  const prev = button('上一页', () => go(current - 1)), next = button('下一页', () => go(current + 1));
  prev.disabled = current <= 1;
  next.disabled = current >= pages;
  foot.append(el('span', '共 ' + data.total + ' 条 · 第 ' + current + ' / ' + pages + ' 页'), prev, next);
  return foot;
}
async function navigate(key, trash = false, page = 1) {
  const box = openBox(key);
  if (!box) return;
  box.append(el('p', '正在读取…', 'meta'));
  try {
    if (key === 'settings') return await showSettings(box);
    if (key === 'media') return await showMedia(box, page);
    if (key === 'categories') return await showCategories(box);
    const items = await api(key + '?inTrash=' + trash + '&page=' + page + '&size=' + perPage);
    if (!box.isConnected) return;
    const tabs = el('div', null, 'tabs');
    for (const [enabled, name] of [[false, '全部内容'], [true, '回收站']]) {
      const tab = button(name, () => navigate(key, enabled));
      tab.setAttribute('aria-pressed', String(trash === enabled)); tabs.append(tab);
    }
    box.replaceChildren(heading(sections[key], button('新建' + sections[key], () => openEditor(key), 'primary')), tabs);
    if (!items.items.length) box.append(el('p', trash ? '回收站为空。' : '还没有' + sections[key] + '。', 'empty'));
    for (const entry of items.items) {
      const state = entry.deletedAt ? '回收站' : statuses[entry.status];
      const meta = [state, visibility[entry.visibility], entry.slug].filter(Boolean).join(' · ');
      box.append(row(entry.title || entry.name || '未命名草稿', meta,
        button(trash ? '查看' : '编辑', () => openEditor(key, entry.id))));
    }
    box.append(pager(items, page, next => navigate(key, trash, next)));
  } catch (err) {
    if (box.isConnected) box.replaceChildren(heading(sections[key]), el('p', err.message, 'message error'),
      button('重新读取', () => navigate(key, trash, page)));
  }
}

const sharedSlug = ['slug', '网址标识', 'text'];
const sort = ['sortOrder', '展示顺序', 'number', 0];
const rank = ['featuredRank', '精选排名（可留空）', 'number'];
const articleFields = [
  ['title', '标题', 'text'], ['articleType', '分区', articleTypes, 'TECH'], sharedSlug,
  ['visibility', '可见性', visibility, 'PRIVATE'], ['summary', '摘要', 'textarea'],
  ['bodyMarkdown', 'Markdown 正文', 'body'], ['tags', '标签（每行一个）', 'list'],
  ['categoryId', '分类', 'categories'], ['contentDate', '内容日期', 'date'],
  ['coverMediaId', '封面媒体 ID', 'mediaId'], rank
];
const projectFields = [
  ['name', '作品名称', 'text'], ['developmentStage', '开发阶段', stages, 'DEVELOPING'], sharedSlug, sort,
  ['summary', '作品简介', 'textarea'], ['bodyMarkdown', 'Markdown 详情', 'body'],
  ['techStack', '技术栈（每行一个）', 'list'], ['coverMediaId', '封面媒体 ID', 'mediaId'],
  ['repositoryUrl', '源码地址', 'text'], ['demoUrl', '演示地址', 'text'], rank
];
const toolFields = [
  ['name', '工具名称', 'text'], ['visibility', '可见性', visibility, 'PRIVATE'], sharedSlug, sort,
  ['description', 'Markdown 说明', 'body'], ['entryUrl', '工具入口', 'text'], ['iconMediaId', '图标媒体 ID', 'mediaId']
];
const categoryFields = [['name', '分类名称', 'text'], sharedSlug, sort];
function editorFields(key) {
  return {articles: articleFields, projects: projectFields, tools: toolFields, categories: categoryFields}[key];
}
function field(spec, data, categories) {
  const [name, caption, type, initial] = spec;
  let control;
  if (typeof type === 'object' || type === 'categories') {
    control = el('select');
    const choices = type === 'categories'
      ? [['', '未分类'], ...categories.map(c => [c.id, c.name])] : Object.entries(type);
    for (const [value, title] of choices) {
      const option = el('option', title);
      option.value = value;
      control.append(option);
    }
  } else if (type === 'textarea' || type === 'body' || type === 'list') {
    control = el('textarea', null, type === 'body' ? 'prose' : '');
    control.rows = type === 'body' ? 13 : 2;
  } else {
    control = el('input');
    control.type = type === 'mediaId' ? 'number' : ['date','number'].includes(type) ? type : 'text';
    if (control.type === 'number') { control.step = '1'; control.min = type === 'mediaId' ? '1' : '0'; }
    if (name === 'slug') control.placeholder = '例如 spring-notes';
  }
  control.name = name;
  const value = data[name] ?? initial ?? '';
  control.value = Array.isArray(value) ? value.join('\n') : value;
  if (type === 'list') control.originalItems = Array.isArray(value) ? [...value] : [];
  return label(caption, control, type === 'body' || type === 'textarea');
}
function payload(form, specs) {
  const data = {};
  for (const [name,,type] of specs) {
    const control = form.elements.namedItem(name);
    const raw = control.value;
    if (['number','categories','mediaId'].includes(type)) data[name] = raw === '' ? null : Number(raw);
    else if (type === 'list') {
      data[name] = raw === control.originalItems.join('\n') ? control.originalItems
        : raw.split(/\r?\n/).map(s => s.trim()).filter(Boolean);
    }
    else if (type === 'body') data[name] = raw;
    else data[name] = raw.trim() || null;
  }
  return data;
}
async function openEditor(key, id) {
  const box = openBox(key);
  if (!box) return;
  box.append(el('p', '正在读取…', 'meta'));
  let item, categories;
  try {
    [item, categories] = await Promise.all([id ? api(key + '/' + id) : Promise.resolve({status: 'DRAFT'}),
      key === 'articles' ? api('categories') : Promise.resolve([])]);
  } catch (err) {
    box.replaceChildren(heading('编辑' + sections[key]), el('p', err.message, 'message error'), button('返回列表', () => navigate(key)));
    return;
  }
  if (!box.isConnected) return;
  drawEditor(box, key, item, categories);
}
function drawEditor(box, key, item, categories = []) {
  const specs = editorFields(key);
  const isCategory = key === 'categories';
  const form = el('form', null, 'sheet');
  const fields = el('div', null, 'fields');
  for (const spec of specs) fields.append(field(spec, item, categories));
  const actions = el('div', null, 'actions');
  const report = el('p', null, 'message'); report.setAttribute('role','status');
  const meta = el('div', null, 'meta');
  form.append(meta, fields, actions, report);
  const slug = form.elements.slug;
  slug.pattern = '[a-z0-9]+(?:-[a-z0-9]+)*';
  slug.maxLength = isCategory ? 100 : 160;
  slug.required = key !== 'articles' || !!item.id;
  if (key === 'articles' && !item.id) slug.placeholder = '留空可自动生成';
  if (isCategory) form.elements.name.required = true;
  const bar = heading((item.id ? '编辑' : '新建') + sections[key], button('返回列表', () => navigate(key, !!item.deletedAt)));
  box.replaceChildren(bar, form);
  form.addEventListener('submit', e => e.preventDefault());
  let changes = 0, saved = 0, chain = Promise.resolve();
  const state = {dirty: false, pending: 0, blocked: false, timer: null};
  edit = state;

  function result(msg, failed = false) { report.textContent = msg; report.classList.toggle('error', failed); }
  function enqueue(task) {
    state.pending++;
    const next = chain.then(async () => { if (box.isConnected) await task(); }).catch(err => {
      if (err.status === 409 && item.id) state.blocked = true;
      result(err.message + (state.blocked ? '。本页编辑保留，可复制内容后重新载入。' : ''), true);
      refreshActions();
    }).finally(() => { state.pending--; });
    chain = next;
    return next;
  }
  function updateMeta() {
    meta.textContent = item.id ? [item.deletedAt ? '回收站' : statuses[item.status], 'ID ' + item.id,
      item.version == null ? '' : '版本 ' + item.version].filter(Boolean).join(' · ') : '';
  }
  function refreshActions() {
    updateMeta(); actions.replaceChildren();
    if (!item.deletedAt) {
      actions.append(button(item.id ? '保存修改' : isCategory ? '创建分类' : '保存草稿',
        () => enqueue(() => save(false)), 'primary'));
    }
    if (item.id && !isCategory) {
      const transitions = item.deletedAt ? [['restore','恢复']] :
        [...(item.status === 'PUBLISHED' ? [['offline','下线']] : [['publish','发布']]), ['trash','移入回收站']];
      for (const [action, caption] of transitions) actions.append(button(caption,
        () => enqueue(() => transition(action)), action === 'trash' ? 'danger' : ''));
      if (state.blocked) actions.append(button('重新载入', async () => {
        if (!window.confirm('重新读取服务器版本将放弃本页修改。继续？')) return;
        const latest = await api(key + '/' + item.id);
        if (!box.isConnected) return;
        clearTimeout(state.timer); drawEditor(box, key, latest, categories);
      }));
    }
    for (const control of fields.querySelectorAll('input,select,textarea')) control.disabled = !!item.deletedAt;
  }
  async function save(automatic) {
    clearTimeout(state.timer);
    if (item.deletedAt || (automatic && (item.status !== 'DRAFT' || state.blocked || changes === saved))) return;
    if (!form.reportValidity()) return;
    const generation = changes, wasNew = !item.id, data = payload(form, specs);
    const previousSlug = form.elements.slug.value;
    if (item.id && !isCategory) data.version = item.version;
    const path = key + (item.id ? '/' + item.id + (automatic ? '/autosave' : '') : '');
    const updated = await api(path, item.id ? 'PUT' : 'POST', data);
    // 原表单保留输入焦点及请求期间的后续文字，只接收服务器的新主键、地址和版本。
    item = updated;
    slug.required = true;
    if (wasNew && form.elements.slug.value === previousSlug && !previousSlug) form.elements.slug.value = updated.slug;
    saved = generation; state.dirty = changes !== saved; state.blocked = false;
    bar.querySelector('h1').textContent = '编辑' + sections[key];
    result(automatic ? '草稿已自动保存' : '已保存');
    refreshActions();
  }
  async function transition(action) {
    if (state.dirty) { result('请先保存当前修改，再变更状态。', true); return; }
    if (action === 'trash' && !window.confirm('将这条内容移入回收站？')) return;
    item = await api(key + '/' + item.id + '/' + action, 'POST', {version: item.version});
    result(state.dirty ? '已更新状态，编辑区还有未保存的修改。' : '已更新状态'); refreshActions();
  }
  form.addEventListener('input', () => {
    state.dirty = true; changes++;
    if (state.blocked) return;
    result('有未保存的修改');
    if (key === 'articles' && item.status === 'DRAFT' && !item.deletedAt) {
      clearTimeout(state.timer); state.timer = setTimeout(() => enqueue(() => save(true)), 1300);
    }
  });
  refreshActions();
}

async function showCategories(box) {
  const list = await api('categories');
  if (!box.isConnected) return;
  box.replaceChildren(heading('分类', button('新建分类', () => openEditor('categories'), 'primary')));
  if (!list.length) box.append(el('p', '还没有分类。', 'empty'));
  for (const entry of list) {
    const modify = button('编辑', () => {
      const pane = openBox('categories');
      if (pane) drawEditor(pane, 'categories', entry);
    });
    const remove = button('删除', async () => {
      if (!window.confirm('删除分类“' + entry.name + '”？')) return;
      await api('categories/' + entry.id, 'DELETE');
      await navigate('categories'); note('已删除分类');
    }, 'danger');
    box.append(row(entry.name, entry.slug + ' · 排序 ' + entry.sortOrder, modify, remove));
  }
}
async function showMedia(box, page) {
  const list = await api('media?page=' + page + '&size=' + perPage);
  if (!box.isConnected) return;
  const form = el('form', null, 'sheet');
  const file = el('input'); file.type = 'file'; file.required = true; file.name = 'file';
  const upload = el('button', '上传文件', 'primary'); upload.type = 'submit';
  const group = el('div', null, 'actions'); group.append(upload);
  form.append(label('选择文件（单个最多 25 MB）', file), group);
  form.addEventListener('submit', async e => {
    e.preventDefault();
    if (upload.disabled || !file.files.length) return;
    if (file.files[0].size > 25 * 1024 * 1024) { note('单个文件最多 25 MB。', true); return; }
    upload.disabled = true; upload.textContent = '正在上传…';
    try {
      await api('media', 'POST', new FormData(form));
      if (box.isConnected) await navigate('media');
      note('已上传，当前仅站主可见。');
    } catch (err) { note(err.message, true); }
    finally { upload.disabled = false; upload.textContent = '上传文件'; }
  });
  box.replaceChildren(heading('媒体'), form);
  const listBox = el('div', null, 'media-list'); box.append(listBox);
  if (!list.items.length) listBox.append(el('p', '还没有媒体文件。', 'empty'));
  for (const m of list.items) {
    const mediaPath = '/media/' + m.id;
    const read = el('a','打开'); read.href = mediaPath; read.target = '_blank'; read.rel = 'noopener noreferrer';
    const copy = button('复制地址', async () => {
      try { await navigator.clipboard.writeText(mediaPath); note('已复制 ' + mediaPath); }
      catch { window.prompt('复制下方媒体地址', mediaPath); }
    });
    const toggle = button(m.visibility === 'PUBLIC' ? '转为私密' : '设为公开', async () => {
      if (m.visibility === 'PUBLIC' &&
          !window.confirm('将文件转为私密？已公开的文章或作品如果引用此文件，访客也将无法读取它。')) return;
      await api('media/' + m.id + '/visibility','PUT',{visibility: m.visibility === 'PUBLIC' ? 'PRIVATE' : 'PUBLIC'});
      if (box.isConnected) await navigate('media', false, page);
    });
    toggle.disabled = m.status !== 'READY';
    const remove = button('删除', async () => {
      if (!window.confirm('删除文件“' + m.name + '”？文件删除后无法恢复。')) return;
      await api('media/' + m.id, 'DELETE');
      if (box.isConnected) await navigate('media', false, list.items.length === 1 ? Math.max(1,page - 1) : page);
      note('文件已删除');
    }, 'danger');
    const size = m.size < 1024 ? m.size + ' B' : m.size < 1048576 ? (m.size / 1024).toFixed(1) + ' KB' : (m.size / 1048576).toFixed(1) + ' MB';
    listBox.append(row(m.name, [mediaPath, size, visibility[m.visibility], statuses[m.status]].join(' · '), read, copy, toggle, remove));
  }
  box.append(pager(list, page, next => navigate('media', false, next)));
}
async function showSettings(box) {
  const [settings, storageProviders] = await Promise.all([api('settings'), api('settings/storage-providers')]);
  if (!box.isConnected) return;
  box.replaceChildren(heading('站点设置'));
  const sheet = el('div', null, 'sheet'); box.append(sheet);
  const specs = [
    ['site_name','网站名称','text'], ['site_description','网站简介','textarea'],
    ['site_timezone','展示时区','text'], ['page_size','每页条数','number'],
    ['media_default_storage','新文件默认存储',storageProviders]
  ];
  for (const spec of specs) {
    const [key] = spec;
    const form = el('form', null, 'setting'), fieldLabel = field(spec, settings, []);
    const control = fieldLabel.querySelector('input,textarea,select');
    // 移除适配器后保留当前配置的显示，让站主明确选择替代项再保存。
    if (key === 'media_default_storage' && settings[key] && !Object.hasOwn(storageProviders, settings[key])) {
      const unavailable = el('option', settings[key] + '（当前未启用）');
      unavailable.value = '';
      unavailable.disabled = true;
      control.prepend(unavailable);
      unavailable.selected = true;
    }
    if (key === 'page_size') { control.min = '1'; control.max = '100'; }
    if (key !== 'site_description') control.required = true;
    const save = el('button', '保存'); save.type = 'submit';
    save.setAttribute('aria-label','保存' + spec[1]);
    form.append(fieldLabel, save);
    form.addEventListener('submit', async e => {
      e.preventDefault();
      if (save.disabled) return;
      save.disabled = true;
      try {
        const value = key === 'page_size' ? Number(control.value) : control.value;
        const response = await api('settings/' + key, 'PUT', {value});
        control.value = response[key];
        note('已保存' + spec[1]);
      } catch (err) { note(err.message, true); }
      finally { save.disabled = false; }
    });
    sheet.append(form);
  }
}

api('session').then(enter).catch(err => showLogin(err.status === 401 ? '' : err.message));

