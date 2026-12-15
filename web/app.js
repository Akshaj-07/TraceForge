'use strict';
const byId = id => document.getElementById(id);
const panel = byId('panel');
const session = document.querySelector('meta[name="workspace-key"]').content;
const titles = {login:'Test Login System',create:'Create investigation',list:'List investigations',view:'View investigation',delete:'Delete investigation',analytics:'Analytics'};
const escape = value => String(value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
let data;
function message(text, error=false) {
    byId('status').textContent = text;
    byId('status').className = error ? 'error' : '';
}
async function request(path, params, body='') {
    const url = '/api/' + path + (params ? '?' + new URLSearchParams(params) : '');
    const response = await fetch(url, {method:params?'POST':'GET', headers:{'X-Workspace-Key':session}, body:params?body:undefined});
    const result = await response.json();
    if (!response.ok) throw Error(result);
    return result;
}
async function run(action) {
    const main = document.querySelector('main');
    if(main.inert) return;
    main.inert = true;
    message('Working…');
    try { await action(); if(byId('status').textContent==='Working…') message(''); }
    catch(e) {message(e.message,true);}
    finally {main.inert=false;}
}
function home() {
    byId('home').hidden=false;
    byId('work').hidden=true;
    panel.replaceChildren();
    message('');
    document.querySelector('nav button').focus();
}
function options() {
    return data.cases.map(c=>'<option value="'+c.id+'">#'+c.id+' · '+escape(c.name)+'</option>').join('');
}
function picker(action) {
    return '<form id="choose"><label class="field">Saved investigation<select id="case" required><option value="">Choose a case</option>'+options()+'</select></label><button class="action">'+action+'</button></form>';
}
function createForm() {
    panel.innerHTML = '<form id="newCase"><label class="field">Investigation name<input id="name" required maxlength="120" placeholder="e.g. Lab login review"></label><label class="field">Evidence source<select id="source"><option value="sample">Use sample logs</option><option value="upload">Upload a log file</option></select></label><div id="uploadFields" hidden><label class="field">Log file<input id="file" type="file" accept=".log,.txt,text/plain"></label><p class="hint">Use one event per line, up to 1 MiB and 5,000 lines.</p><pre>timestamp|user|host|action|detail\n2026-01-15 09:12:00|asha|lab-01|LOGIN_FAILED|Invalid password</pre></div><button class="action">Create case</button></form>';
    byId('source').onchange = () => {
        const upload = byId('source').value === 'upload';
        byId('uploadFields').hidden = !upload;
        byId('file').required = upload;
    };
    byId('newCase').onsubmit = e => {
        e.preventDefault();
        run(async () => {
            const params={title:byId('name').value.trim()};
            const source=byId('source').value;
            let body='';
            if(source==='upload') {
                const file=byId('file').files[0];
                if(file.size>1048576) throw Error('Choose a file of 1 MiB or less.');
                params.name=file.name;
                body=await file.text();
            }
            const result=await request(source,params,body);
            panel.innerHTML='<h2>Investigation #'+result.id+' created</h2><p>'+escape(params.title)+'</p><button class="action" id="openCase">View findings</button>';
            byId('openCase').onclick=()=>run(()=>showCase(result.id));
        });
    };
}
async function showCase(id, openEvents=false) {
    const result = await request('view',{id});
    data = (await request('state')).data;
    byId('title').textContent = titles.view;
    panel.innerHTML = '<button class="action" id="manage">Manage security events</button><pre id="report"></pre>';
    const alerts=caseAlerts(id);
    if (alerts.length) {
        const summary=alerts.map(a=>'<section class="alert-item">'+describeAlert(a)+'</section>').join('');
        panel.insertAdjacentHTML('afterbegin',summary+(data.admin?'<button id="reviewCase">Review alerts</button> ':'')+'<hr>');
        if(data.admin) byId('reviewCase').onclick=()=>run(()=>adminPage(id));
    }
    byId('report').textContent = result.report;
    byId('manage').onclick = () => manageEvents(id);
    if (openEvents) manageEvents(id);
}
function manageEvents(id) {
    const events = data.events.filter(e => e.case_id == id);
    const caseName = data.cases.find(c => c.id == id)?.name || '';
    panel.innerHTML = '<h2>Security events · #'+Number(id)+'</h2><p>'+escape(caseName)+'</p>'+
        '<button class="action" id="add">Add event</button><button class="action secondary" id="findings">Case findings</button>'+
        '<div class="scroll"><table><thead><tr><th>Time</th><th>User / host</th><th>Action</th><th>Status</th><th></th></tr></thead><tbody id="records"></tbody></table></div>';
    byId('records').innerHTML = events.map(e => '<tr><td>'+escape(e.event_time)+'</td><td>'+escape(e.user_name)+'<br>'+escape(e.host_name)+'</td><td>'+escape(e.action_name)+'</td><td>'+escape(e.event_state)+'</td><td><button type="button" data-event="'+e.position_no+'">Open</button></td></tr>').join('');
    if (!events.length) byId('records').innerHTML='<tr><td colspan="5">No saved events in this case.</td></tr>';
    byId('findings').onclick = () => run(() => showCase(id));
    byId('add').onclick = () => addEventForm(id);
    byId('records').onclick = event => {
        const key = event.target.closest('[data-event]')?.dataset.event;
        if (key) editEvent(id,events.find(e => e.position_no == key));
    };
}
function addEventForm(id) {
    panel.innerHTML = '<h2>Add security event</h2><form id="eventForm">'+
        '<label class="field">Date and time<input name="time" type="datetime-local" step="1" required></label>'+
        '<label class="field">User account<input name="user" maxlength="255" required></label>'+
        '<label class="field">Hostname or IP address<input name="host" maxlength="255" required></label>'+
        '<label class="field">Event type<input name="action" list="actions" maxlength="255" required></label>'+
        '<datalist id="actions">'+['LOGIN_SUCCESS','LOGIN_FAILED','FILE_ACCESS_DENIED','ACCOUNT_CREATED','PRIVILEGE_GRANTED','DATA_EXPORT'].map(a=>'<option value="'+a+'"></option>').join('')+'</datalist>'+
        '<label class="field">Details<input name="detail" maxlength="2000" required></label>'+
        '<button class="action">Save event</button><button type="button" class="action secondary" id="cancel">Cancel</button></form>';
    byId('cancel').onclick = () => manageEvents(id);
    byId('eventForm').onsubmit = event => {
        event.preventDefault();
        const fields=Object.fromEntries(new FormData(event.currentTarget));
        let time=fields.time.replace('T',' ');
        if(time.length===16) time+=':00';
        run(async()=>{
            await request('addEvent',{id,time,user:fields.user,host:fields.host,action:fields.action},fields.detail);
            await showCase(id,true);
            message('Event saved and case findings updated.');
        });
    };
}
function editEvent(id,e) {
    panel.innerHTML = '<h2>Event #'+e.position_no+'</h2><p>'+escape(e.event_time)+' · '+escape(e.user_name)+' @ '+escape(e.host_name)+'</p>'+
        '<strong>'+escape(e.action_name)+'</strong><p>'+escape(e.detail)+'</p><p class="hint">'+escape(e.finding || 'No detection rule matched.')+'</p>'+
        '<label class="field">Event status<select id="state">'+['Open','In review','Reviewed','Resolved'].map(s=>'<option>'+s+'</option>').join('')+'</select></label>'+
        '<button class="action" id="saveState">Save status</button><button class="action secondary" id="eventsBack">Back to events</button>'+
        '<hr><button id="remove" class="action danger">Delete event</button><div id="confirmEvent"></div>';
    if(e.alert_no) {
        byId('state').closest('label').replaceWith(document.createTextNode('Alert status · '+e.event_state+' '));
        byId('saveState').remove();
        if(data.admin) {
            byId('eventsBack').insertAdjacentHTML('beforebegin','<button id="reviewEvent">Review alerts</button>');
            byId('reviewEvent').onclick=()=>run(()=>adminPage(id));
        }
    } else {
        byId('state').value=e.event_state;
    }
    byId('eventsBack').onclick = () => manageEvents(id);
    if(!e.alert_no) byId('saveState').onclick = () => run(async()=>{
        await request('eventStatus',{id,event:e.position_no,state:byId('state').value});
        await showCase(id,true);
        message('Event status saved.');
    });
    byId('remove').onclick = () => {
        byId('remove').hidden=true;
        byId('confirmEvent').innerHTML='<p>Permanently delete this event and recalculate the case findings?</p><button id="yes" class="action danger">Confirm deletion</button><button id="no" class="action secondary">Cancel</button>';
        byId('no').onclick=()=>editEvent(id,e);
        byId('yes').onclick=()=>run(async()=>{
            await request('deleteEvent',{id,event:e.position_no});
            await showCase(id,true);
            message('Event deleted and case findings updated.');
        });
    };
}
function activityByDay(events) {
    const days = new Map();
    for (const event of events) {
        const day = event.event_time.slice(0, 10);
        const counts = days.get(day) || {events:0, flagged:0};
        counts.events++;
        if (event.finding) counts.flagged++;
        days.set(day, counts);
    }
    const recent = [...days].sort(([a],[b]) => b.localeCompare(a)).slice(0,7).reverse();
    const peak = recent.reduce((max,[,day]) => Math.max(max,day.events),1);
    return recent.map(([date,day]) =>
        '<div class="day-row"><time>'+escape(date)+'</time><progress aria-label="Events on '+escape(date)+'" max="'+peak+'" value="'+day.events+'"></progress><b>'+day.events+'</b><span>'+day.flagged+' flagged</span></div>'
    ).join('');
}
function ranking(events, field) {
    const counts = new Map();
    for (const event of events) counts.set(event[field], (counts.get(event[field]) || 0) + 1);
    return [...counts].sort(([a,n],[b,m]) => m-n || a.localeCompare(b)).slice(0,3);
}
function rankedList(events, field, empty) {
    const rows = ranking(events,field);
    if (!rows.length) return '<p class="hint">'+empty+'</p>';
    return '<ul class="rank">'+rows.map(([label,count]) =>
        '<li><span>'+escape(label)+'</span><b>'+count+'</b></li>'
    ).join('')+'</ul>';
}
function renderAnalytics() {
    panel.innerHTML = '<div class="analytics-controls"><label class="field">Investigation<select id="scope"><option value="">All my investigations</option>'+options()+'</select></label><button type="button" id="refreshStats">Refresh</button></div><div id="totals" aria-live="polite"></div>';
    byId('scope').onchange = showAnalytics;
    byId('refreshStats').onclick = () => run(async () => {
        const selected = byId('scope').value;
        data = (await request('state')).data;
        renderAnalytics();
        if (data.cases.some(c => String(c.id) === selected)) {
            byId('scope').value = selected;
            showAnalytics();
        }
        message('Analytics refreshed.');
    });
    showAnalytics();
}
function showAnalytics() {
    const selected = byId('scope').value;
    const cases = data.cases.filter(c => !selected || String(c.id) === selected);
    const events = data.events.filter(e => !selected || String(e.case_id) === selected);
    const totals = byId('totals');
    if (!events.length) {
        totals.innerHTML = '<h2>No saved events yet</h2><p>Create an investigation with the built-in sample logs or upload a log to see its activity here.</p><button class="action" id="startCase">Create investigation</button>';
        byId('startCase').onclick = () => run(() => openPage('create'));
        return;
    }

    const failed = events.filter(e => e.action_name === 'LOGIN_FAILED');
    const succeeded = events.filter(e => e.action_name === 'LOGIN_SUCCESS').length;
    const attempts = succeeded + failed.length;
    const flagged = events.filter(e => e.finding);
    const pending = flagged.filter(e => ['Open','In review','Investigating'].includes(e.event_state));
    const metrics = [
        ['Events',events.length,cases.length === 1 ? '1 investigation' : cases.length+' investigations'],
        ['Login attempts',attempts,succeeded+' successful · '+failed.length+' failed'],
        ['Failure rate',attempts ? (100*failed.length/attempts).toFixed(1)+'%' : '—',attempts ? 'Of all login attempts' : 'No login attempts'],
        ['Flagged events',flagged.length,pending.length+' awaiting review']
    ];
    const summaries = new Map(cases.map(c => [c.id,{name:c.name,id:c.id,high:0,pending:0}]));
    for (const event of pending) {
        const row = summaries.get(event.case_id);
        row.pending++;
        if (event.severity === 'HIGH') row.high++;
    }
    const queue = [...summaries.values()].filter(r => r.pending).sort((a,b) => b.high-a.high || b.pending-a.pending || b.id-a.id);
    totals.innerHTML = '<div class="stats-cards">'+metrics.map(([label,count,caption]) =>
        '<section><small>'+label+'</small><strong>'+count+'</strong><span>'+caption+'</span></section>'
    ).join('')+'</div><section class="stats-section"><h2>Event activity</h2><p class="hint">Up to seven most recent dates with recorded events.</p>'+activityByDay(events)+'</section>'+
        '<div class="stats-columns"><section><h2>Accounts with failed logins</h2>'+rankedList(failed,'user_name','No failed logins recorded.')+'</section>'+
        '<section><h2>Most flagged actions</h2>'+rankedList(flagged,'action_name','No actions flagged.')+'</section></div>'+
        '<section class="stats-section"><h2>Cases needing review</h2>'+
        (queue.length ? '<p class="hint">Open and investigating events, ordered by high-severity count.</p><div class="scroll"><table><thead><tr><th>Investigation</th><th>Pending</th><th>High severity</th><th></th></tr></thead><tbody>'+
        queue.map(row=>'<tr><td>#'+row.id+' · '+escape(row.name)+'</td><td>'+row.pending+'</td><td>'+row.high+'</td><td><button data-review="'+row.id+'">Review case</button></td></tr>').join('')+
        '</tbody></table></div>' : '<p class="hint">No flagged events are awaiting review.</p>')+'</section>';
    totals.querySelectorAll('[data-review]').forEach(button => button.onclick = () =>
        run(() => showCase(Number(button.dataset.review),true)));
}
function pendingAlert(alert) {
    return alert.state === 'Open' || alert.state === 'Investigating';
}
function caseAlerts(id) {
    return data.alerts.filter(a => a.case_id == id);
}
function alertMark(id) {
    const alerts = caseAlerts(id);
    const count = alerts.filter(pendingAlert).length;
    if (count) return '<span class="red-alert">● '+count+' active alert'+(count===1?'':'s')+'</span>';
    return alerts.length ? '<span class="hint">'+escape(alerts[0].state)+'</span>' : '';
}
function isIPv4(text) {
    return /^(0|[1-9]\d{0,2})(\.(0|[1-9]\d{0,2})){3}$/.test(text) &&
        text.split('.').every(n => Number(n) <= 255);
}
function describeAlert(alert) {
    const source = alert.source_file === 'Test Login System' ? 'Login system' : 'Case evidence';
    const message = alert.action_name === 'LOGIN_FAILED'
        ? alert.event_count+' failed logins · '+alert.finding : alert.finding;
    return '<div class="alert-head"><strong class="'+(pendingAlert(alert)?'red-alert':'')+'">'+
        (pendingAlert(alert)?'● ':'')+escape(alert.state)+'</strong><span>'+escape(alert.event_time)+'</span></div>'+
        '<p>'+escape(message)+'</p><p class="hint">'+source+' · '+escape(alert.user_name)+' · '+
        (isIPv4(alert.host_name)?'IP ':'Host ')+escape(alert.host_name)+'</p>';
}
function renderAdmin(rows, blocks, filter) {
    const alerts = rows.filter(a=>!filter || a.case_id==filter);
    const blocked = new Set(blocks.map(b=>b.ip));
    byId('title').textContent='Alert review';
    const addresses = blocks.map((b,index)=>
        '<div class="alert-item"><strong>'+escape(b.ip)+'</strong> · '+escape(b.reason)+
        '<p>Blocked until '+escape(new Date(b.expires_at*1000).toLocaleString())+'</p>'+
        '<button data-unblock="'+index+'">Unblock IP</button></div>').join('');
    const records = alerts.map((a,index) => {
        const state = ['Investigating','Resolved','False positive'].map(s=>
            '<option '+(a.state===s?'selected':'')+'>'+s+'</option>').join('');
        const canBlock = isIPv4(a.host_name) && !blocked.has(a.host_name);
        return '<section class="alert-item"><h3>#'+a.case_id+' · '+escape(a.case_name)+'</h3>'+
            describeAlert(a)+(a.changed_by?'<small>Last updated by '+escape(a.changed_by)+' · '+escape(a.changed_at.replace('T',' '))+'</small>':'')+
            '<form class="alert-form" data-index="'+index+'"><label>Alert status<select name="state" required>'+
            '<option disabled value="" '+(a.state==='Open'?'selected':'')+'>Choose status</option>'+state+'</select></label>'+
            '<button class="action">Save alert status</button></form>'+
            (canBlock?'<button data-block="'+index+'" class="danger">Block IP</button>':'')+'</section>';
    }).join('');
    panel.innerHTML='<div class="review-tools"><button id="reloadAlerts">Refresh</button>'+
        (filter?'<button id="allAlerts">All alerts</button>':'')+'</div>'+
        (addresses?'<h2>Blocked addresses</h2>'+addresses:'')+
        '<h2>Security alerts</h2>'+(records||'<p>No alerts to review.</p>');
    byId('reloadAlerts').onclick=()=>run(()=>adminPage(filter));
    if(filter) byId('allAlerts').onclick=()=>run(()=>adminPage());
    panel.querySelectorAll('.alert-form').forEach(form=>{
        form.onsubmit=event=>{
            event.preventDefault();
            const a=alerts[form.dataset.index];
            run(async()=>{
                await request('alertStatus',{id:a.case_id,event:a.position_no,state:form.elements.state.value});
                await adminPage(filter);
                message('Alert status saved.');
            });
        };
    });
    panel.querySelectorAll('[data-unblock]').forEach(button=>{
        button.onclick=()=>run(async()=>{
            await request('unblock',{ip:blocks[button.dataset.unblock].ip});
            await adminPage(filter);
            message('IP unblocked.');
        });
    });
    panel.querySelectorAll('[data-block]').forEach(button=>{
        button.onclick=()=>{
            const a=alerts[button.dataset.block];
            const form=document.createElement('form');
            form.innerHTML='<p>Block new sign-ins and registrations from <b>'+escape(a.host_name)+
                '</b> for 15 minutes? Existing sessions stay active.</p>'+
                (a.host_name.startsWith('127.')?'<p class="red-alert">This is a local address. All users on this computer may be affected.</p>':'')+
                '<label class="field">Reason<input name="reason" required maxlength="240"></label>'+
                '<button class="action danger">Confirm block</button><button class="action secondary" type="button">Cancel</button>';
            button.hidden=true;
            button.after(form);
            form.elements.reason.focus();
            form.querySelector('[type=button]').onclick=()=>{form.remove();button.hidden=false;};
            form.onsubmit=e=>{
                e.preventDefault();
                run(async()=>{
                    await request('block',{id:a.case_id,event:a.position_no},form.elements.reason.value);
                    await adminPage(filter);
                    message('IP blocked for 15 minutes.');
                });
            };
        };
    });
}
async function adminPage(filter) {
    const result=await request('alerts');
    renderAdmin(result.alerts,result.blocks,filter);
}
function adminAccess(admin,setup) {
    if (admin) {
        panel.insertAdjacentHTML('beforeend','<hr><button class="action" id="adminReview">Review alerts</button>');
        byId('adminReview').onclick=()=>run(()=>adminPage());
    } else if(setup) {
        panel.insertAdjacentHTML('beforeend','<hr><details><summary>Set up administrator</summary>'+
            '<form id="claim"><p>Use the one-time code shown in the TraceForge terminal to make your signed-in account the administrator.</p>'+
            '<label class="field">Setup code<input name="code" type="password" autocomplete="off" required></label>'+
            '<button class="action">Enable administrator</button></form></details>');
        byId('claim').onsubmit=e=>{
            e.preventDefault();
            run(async()=>{
                await request('setupAdmin',{},byId('claim').elements.code.value);
                await loginForm();
                message('Administrator enabled. Choose Review alerts.');
            });
        };
    }
}

async function loginForm(nextPage) {
    const {user,admin,setup}=await request('session');
    if(user){
        panel.innerHTML='<p>Signed in as <b>'+escape(user)+'</b>.</p><button class="action" id="logout">Sign out</button>';
        adminAccess(admin,setup);
        byId('logout').onclick=()=>run(async()=>{
            await request('logout',{}); data=null; await loginForm(nextPage); message('Signed out.');
        });
        return;
    }
    panel.innerHTML='<form id="credentials"><h2>Sign in</h2><label class="field">User ID<input name="userId" required maxlength="40" autocomplete="username"></label>'+
        '<label class="field">Password<input name="password" type="password" required maxlength="128" autocomplete="current-password"></label>'+
        '<button class="action">Sign in</button><button class="action secondary" type="button" id="switch">Create an account</button></form>';
    const form=byId('credentials');
    let registering=false;
    function mode(value){
        registering=value;
        form.querySelector('h2').textContent=value?'Create an account':'Sign in';
        form.querySelector('.action').textContent=value?'Create account':'Sign in';
        byId('switch').textContent=value?'Use existing ID':'Create an account';
        form.elements.password.autocomplete=value?'new-password':'current-password';
        form.elements.password.value='';
        form.elements.password.minLength=value?8:1;
    }
    byId('switch').onclick=()=>{mode(!registering);message(registering?'Choose an ID (3–40 letters, digits, dots, dashes or underscores) and a password of at least 8 characters.':'');};
    form.onsubmit=e=>{
        e.preventDefault();
        run(async()=>{
            const userId=form.elements.userId.value.trim();
            const password=form.elements.password.value;
            form.elements.password.value='';
            await request(registering?'register':'login',{userId},password);
            if(registering){mode(false);message('Account created. Enter your password to test your login.');}
            else {
                if(nextPage) await openPage(nextPage); else home();
                message('Signed in as '+userId+'.');
            }
        });
    };
}
function promptForId(page) {
    panel.innerHTML='<form id="lookup"><label class="field">Your user ID<input name="userId" required maxlength="40" autocomplete="username"></label>'+
        '<label class="field">Case ID (optional)<input name="caseId" type="number" min="1" placeholder="All my cases"></label>'+
        '<button class="action">Find investigations</button></form>';
    byId('lookup').onsubmit=e=>{
        e.preventDefault();
        const fields=new FormData(e.currentTarget);
        run(async()=>{
            data=await request('lookup',{userId:fields.get('userId').trim()});
            const caseId=fields.get('caseId');
            if(caseId) data.cases=data.cases.filter(c=>String(c.id)===caseId);
            displayResults(page);
        });
    };
}
async function openPage(page) {
    byId('home').hidden=true;
    byId('work').hidden=false;
    byId('title').textContent=titles[page];
    panel.replaceChildren();
    if(page==='login'){await loginForm();return;}
    if(!(await request('session')).user){
        byId('title').textContent=titles.login;
        await loginForm(page);return;
    }
    if(page==='create') {createForm();return;}
    if(page!=='analytics'){promptForId(page);return;}
    data=(await request('state')).data;
    displayResults(page);
}
function displayResults(page){
    if(page==='analytics'){renderAnalytics();return;}
    if(!data.cases.length){panel.textContent='No matching investigations for this ID.';return;}
    if(page==='list') {
        panel.innerHTML='<div class="scroll"><table><thead><tr><th>Case ID</th><th>Investigation name</th><th>Status</th></tr></thead><tbody>'+data.cases.map(c=>'<tr><td>#'+c.id+'</td><td>'+escape(c.name)+'</td><td>'+escape(c.status)+' '+alertMark(c.id)+'</td></tr>').join('')+'</tbody></table></div>';
    } else {
        panel.innerHTML=picker(page==='view'?'View findings':'Continue');
        if(page==='view'){
            const marked=data.cases.filter(c=>caseAlerts(c.id).length);
            panel.insertAdjacentHTML('beforeend',marked.map(c=>'<p>#'+c.id+' · '+escape(c.name)+' '+alertMark(c.id)+'</p>').join(''));
        }
        byId('choose').onsubmit=e=>{
            e.preventDefault();
            const id=byId('case').value;
            if(page==='view') {run(()=>showCase(id));return;}
            const name=byId('case').selectedOptions[0].textContent;
            panel.innerHTML='<h2>Delete '+escape(name)+'?</h2><p>This permanently removes the case and its saved evidence.</p><button class="action danger" id="confirm">Delete case</button><button class="action secondary" id="cancel">Cancel</button>';
            byId('cancel').onclick=()=>run(()=>openPage('delete'));
            byId('confirm').onclick=()=>run(async()=>{
                await request('delete',{id});
                panel.textContent='Investigation #'+id+' deleted.';
            });
        };
    }
}
document.querySelectorAll('[data-page]').forEach(button=>button.onclick=()=>run(()=>openPage(button.dataset.page)));
byId('back').onclick=home;
