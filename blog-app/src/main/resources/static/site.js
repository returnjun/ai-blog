import MarkdownIt from '/vendor/markdown-it/markdown-it.mjs';

const markdown = new MarkdownIt({html: false, linkify: false, typographer: false});
const main = document.querySelector('#main');
const labels = {articles: '文章', projects: '作品', tools: '工具', about: '关于我'};
const types = {TECH:'技术', LIFE:'生活', DIARY:'日记', PAGE:'独立页面'};
const stages = {DEVELOPING:'开发中', COMPLETED:'已完成', MAINTAINING:'维护中', ARCHIVED:'已归档'};
const params = new URLSearchParams(location.search);
const parts = location.pathname.split('/').filter(Boolean);
const section = parts[0] === 'catalog' ? 'tools' : (parts[0] in labels ? parts[0] : 'articles');
const slug = section === 'about' ? 'about' : (parts[0] === 'catalog' ? parts[2] : parts[1]);
let settings = {};

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text != null) element.textContent = text;
  if (className) element.className = className;
  return element;
}
function link(label, href, style) {
  const element = node('a', label, style);
  element.href = href;
  return element;
}
function queryLink(changes) {
  const next = new URLSearchParams(params);
  next.delete('page');
  for (const [key,value] of Object.entries(changes)) {
    if (value == null || value === '') next.delete(key); else next.set(key, value);
  }
  return '/' + section + (next.size ? '?' + next.toString() : '');
}
async function read(path) {
  const response = await fetch(path, {headers: {Accept: 'application/json'}});
  const body = await response.json();
  if (!response.ok) throw Object.assign(new Error(body.info || '暂时无法读取'), {status: response.status});
  return body.data;
}
function date(iso) {
  return iso ? new Intl.DateTimeFormat('zh-CN', {year:'numeric',month:'long',day:'numeric',
          timeZone: settings.site_timezone || 'Asia/Shanghai'}).format(new Date(iso)) : '';
}
function detailPath(item) {
  return (section === 'tools' ? '/catalog/tools/' : '/' + section + '/') + encodeURIComponent(item.slug);
}
function header() {
  const mast = node('section', null, 'mast');
  const title = node('div');
  title.append(node('h1', {articles:'文章手记', projects:'作品集', tools:'工具目录'}[section]));
  if (section === 'articles') title.append(node('p', settings.site_description));
  const art = node('div', null, 'print');
  art.setAttribute('aria-hidden','true');
  mast.append(title,art);
  return mast;
}
function controls(categories) {
  const controls = node('div',null,'controls');
  const choices = node('div',null,'pills');
  const key = section === 'articles' ? 'type' : 'developmentStage';
  const values = section === 'articles' ? {TECH:'技术',LIFE:'生活',DIARY:'日记'} : stages;
  for (const [value,title] of [['','全部'], ...Object.entries(values)]) {
    const current = (params.get(key) || '') === value;
    const a = link(title,queryLink({[key]:value}),current ? 'pill active' : 'pill');
    if (current) a.setAttribute('aria-current','true');
    choices.append(a);
  }
  controls.append(choices);
  const form = node('form',null,'search');
  const searchKey = section === 'articles' ? 'keyword' : 'tech';
  const input = node('input');
  input.type='search';
  input.placeholder = section === 'articles' ? '搜索文章' : '按技术栈名称查找';
  input.setAttribute('aria-label',input.placeholder);
  input.value=params.get(searchKey) || '';
  const submit=node('button','查找');
  submit.type='submit';
  form.append(input,submit);
  form.addEventListener('submit',event=>{event.preventDefault();location.assign(queryLink({[searchKey]:input.value.trim()}));});
  controls.append(form);
  if (categories.length) {
    const select=node('select');
    select.setAttribute('aria-label','按分类筛选');
    select.append(new Option('所有分类',''));
    for (const category of categories) select.append(new Option(category.name,String(category.id)));
    select.value=params.get('categoryId') || '';
    select.addEventListener('change',()=>location.assign(queryLink({categoryId:select.value})));
    controls.append(select);
  }
  if (params.get('tag')) controls.append(link('标签：'+params.get('tag')+' ×',queryLink({tag:null}),'pill active'));
  return controls;
}
function tagList(values) {
  const container = node('div',null,'tags');
  for (const tag of values || []) {
    const base = section === 'projects' ? '/projects?tech=' : '/articles?tag=';
    container.append(link(tag,base+encodeURIComponent(tag),'tag'));
  }
  return container;
}
function itemRow(item) {
  const row=node('article',null,'row'), content=node('div');
  const meta=[types[item.articleType] || stages[item.developmentStage], date(item.publishedAt)].filter(Boolean);
  if (meta.length) content.append(node('div',meta.join('  ·  '),'meta'));
  const title=node('h3'); title.append(link(item.title || item.name,detailPath(item)));
  content.append(title);
  if(item.summary) content.append(node('p',item.summary));
  if(item.tags?.length || item.techStack?.length) content.append(tagList(item.tags || item.techStack));
  row.append(content);
  const mediaId=item.coverMediaId || item.iconMediaId;
  if(mediaId) {
    const image=node('img',null,'thumb');
    image.src='/media/'+mediaId; image.alt=''; image.loading='lazy'; row.append(image);
  } else {
    const arrow=link('↗',detailPath(item),'arrow');
    arrow.setAttribute('aria-label','阅读'+(item.title || item.name)); row.append(arrow);
  }
  return row;
}
async function listing() {
  const page=Number(params.get('page') || 1);
  const size=Number(settings.page_size) || 10;
  const args=new URLSearchParams(params);
  args.set('size',String(Math.min(100,size)));
  args.set('page',String(page));
  const [result,categories]=await Promise.all([read('/api/v1/'+section+'?'+args),
      section==='articles' ? read('/api/v1/categories') : Promise.resolve([])]);
  const catalog=node('section',null,'catalog');
  const heading=node('div',null,'sectionhead');
  heading.append(node('h2',section==='articles' ? '文章目录' : labels[section]+'列表'),node('span',result.total+' 条','counter'));
  if(section!=='tools') catalog.append(controls(categories));
  catalog.append(heading);
  for(const item of result.items) catalog.append(itemRow(item));
  if(!result.items.length) catalog.append(node('p',params.size ? '当前条件下没有结果。' : '暂时没有公开的'+labels[section]+'。','empty'));
  const last=Math.ceil(result.total/Number(args.get('size')));
  if(last>1 || page>1) {
    const nav=node('nav',null,'paging'); nav.setAttribute('aria-label','分页');
    if(page>1) nav.append(link('← 上一页',queryLink({page:page-1})));
    nav.append(node('span',page+' / '+Math.max(1,last),'meta'));
    if(page<last) nav.append(link('下一页 →',queryLink({page:page+1})));
    catalog.append(nav);
  }
  main.replaceChildren(header(),catalog);
}
function safeAction(label, value) {
  if(!value) return null;
  try {
    const url=new URL(value,location.origin);
    return ['https:','http:'].includes(url.protocol) ? link(label,url.href,'button') : null;
  } catch {return null;}
}
async function detail() {
  const from = section === 'about' ? 'articles' : section;
  const item=await read('/api/v1/'+from+'/'+encodeURIComponent(decodeURIComponent(slug)));
  const article=node('article',null,'detail'), top=node('header');
  top.append(link('← '+labels[from],'/'+from,'back'));
  top.append(node('h1',item.title || item.name));
  const meta=[types[item.articleType] || stages[item.developmentStage],date(item.publishedAt)].filter(Boolean).join('  ·  ');
  if(meta) top.append(node('div',meta,'meta'));
  if(item.summary) top.append(node('p',item.summary,'lead'));
  if(item.tags?.length || item.techStack?.length) top.append(tagList(item.tags || item.techStack));
  article.append(top);
  if(item.coverMediaId) {
    const cover=node('img',null,'cover');cover.src='/media/'+item.coverMediaId;cover.alt='';article.append(cover);
  }
  const body=node('div',null,'markdown');
  body.innerHTML=markdown.render(item.bodyMarkdown || item.description || '');
  article.append(body);
  const actions=node('div',null,'actions');
  for(const [label,url] of [['查看源码',item.repositoryUrl],['打开演示',item.demoUrl],['进入工具',item.entryUrl]]) {
    const button=safeAction(label,url);if(button) actions.append(button);
  }
  article.append(actions);main.replaceChildren(article);
  document.title=(item.title || item.name)+' · '+settings.site_name;
}
try {
  settings=await read('/api/v1/settings');
  for(const brand of document.querySelectorAll('[data-name]')) brand.textContent=settings.site_name;
  document.title=labels[section]+' · '+settings.site_name;
  document.querySelector('nav a[href="/'+section+'"]')?.setAttribute('aria-current','page');
  if(slug) await detail(); else await listing();
} catch(error) {
  const view=node('section',null,'error');
  view.append(node('h1',error.status===404?'内容暂不可见':'页面暂时无法读取'),
      node('p',error.status===404?'这项内容尚未公开，或地址已发生变化。':error.message),link('返回首页','/','back'));
  main.replaceChildren(view);
}
