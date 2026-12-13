"use strict";
const $ = selector => document.querySelector(selector);
const paths = {
  ticket:"M3 5h18v5a2 2 0 0 0 0 4v5H3v-5a2 2 0 0 0 0-4z M15 5v2m0 4v2m0 4v2",
  store:"M4 11v10h16V11 M2 9l2-6h16l2 6a3.33 3.33 0 0 1-6.66 0 3.34 3.34 0 0 1-6.68 0A3.33 3.33 0 0 1 2 9 M9 21v-6h6v6",
  activity:"M2 12h5l4-9 4 18 3-9h4",
  db:"M3 6a9 3.5 0 1 0 18 0 9 3.5 0 1 0-18 0v12a9 3.5 0 0 0 18 0V6M3 12a9 3.5 0 0 0 18 0",
  code:"M7 6l-6 6 6 6m10 0 6-6-6-6M14 3l-4 18",
  arrow:"M6 18 18 6M6 6h12v12",
  wave:"M2 10v4m5-9v14m5-17v20m5-15v10m5-8v6",
  calendar:"M4 5h16v16H4zM8 3v4m8-4v4M4 11h16",
  refresh:"M20 10a8.3 8.3 0 1 0-1 7M20 4v6h-6",
  search:"M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 6 6",
  right:"m9 6 6 6-6 6",left:"m15 6-6 6 6 6",close:"M6 6l12 12M6 18 18 6",
  plus:"M12 4v16M4 12h16",
  person:"M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0M4 21a8 7 0 0 1 16 0",
  trash:"M3 6h18M9 6V3h6v3m-10 0 1 15h12l1-15M10 10v7m4-7v7",
  check:"M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M8 12l3 3 5-6",
  scan:"M3 8V3h5m8 0h5v5m0 8v5h-5m-8 0H3v-5m0-4h18M8 8v8m4-8v8m4-8v8"
};
function icon(name) {
  return `<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[name]}"/></svg>`;
}
document.querySelectorAll("[data-icon]").forEach(i => i.outerHTML=icon(i.dataset.icon));
const stages = { REGISTERED:"Registered", PRECHECKED:"Prechecked", CHECKED_IN:"Checked in" };
const statuses = { FRESH:"Fresh", ...stages, BLOCKED:"Blocked", REFUNDED:"Refunded" };
const tiers = { GA:"GA", VIP:"VIP", BACKSTAGE:"Backstage" };
const dialog = $("dialog"), notice = $("#notice"), search = $("#query");
const zone = "Europe/Bucharest";
let tickets=[], sponsors=[], events=[], page="Tickets", offset=0, noticeTimer, photoURL, qrURL;
const pageSize=10;

function esc(value) {
  const node=document.createElement("span");
  node.textContent=value ?? "";
  return node.innerHTML.replaceAll('"',"&quot;").replaceAll("'","&#39;");
}
function options(items, selected) {
  return Object.entries(items).map(([v,label]) =>
    `<option value="${v}" ${v===selected?"selected":""}>${label}</option>`).join("");
}
$("#status").innerHTML=options({"":"All statuses",...statuses});
$("#tier").innerHTML=options({"":"All tiers",...tiers});

function notify(message, error=false) {
  clearTimeout(noticeTimer);
  (dialog.open ? dialog : document.body).append(notice);
  notice.textContent=message;
  notice.className=error?"error":"";
  notice.hidden=false;
  noticeTimer=setTimeout(()=>notice.hidden=true,4500);
}
async function request(path, method="GET", body, binary=false, signal) {
  const headers={"X-Festival-Admin":"1"};
  if(body && !(body instanceof Blob)) {
    headers["Content-Type"]="application/json";
    body=JSON.stringify(body);
  }
  const response=await fetch(path,{method,headers,body,signal,cache:"no-store"});
  if(!response.ok) {
    const {detail}=await response.json().catch(()=>({}));
    throw new Error(Array.isArray(detail)?detail[0].msg:detail || "Request failed.");
  }
  return binary ? response.blob() : response.json();
}
function run(action) {
  return async event => {
    event?.preventDefault();
    const button=event?.submitter ?? event?.currentTarget;
    if(button) button.disabled=true;
    try { await action(event); }
    catch(error) { notify(error.message,true); }
    finally { if(button) button.disabled=false; }
  };
}
const visited=(ticket,bit) => Boolean(BigInt("0x"+ticket.sponsor_hex) & (1n<<BigInt(bit)));
const visits=ticket => sponsors.filter(s=>visited(ticket,s.bit)).length;

let activeRefresh, pollTimer, updateDetail;
async function refresh() {
  // A refresh after a local edit takes priority over an older snapshot.
  clearTimeout(pollTimer);
  activeRefresh?.abort();
  const controller=new AbortController();
  activeRefresh=controller;
  const timeout=setTimeout(()=>controller.abort(),10000);
  try {
    const next=await Promise.all(["/api/tickets","/admin/sponsors","/admin/events"]
      .map(url=>request(url,"GET",undefined,false,controller.signal)));
    if(activeRefresh!==controller) return;
    const changed=!$("#connection").classList.contains("online") ||
      JSON.stringify(next)!==JSON.stringify([tickets,sponsors,events]);
    [tickets,sponsors,events]=next;
    const now=new Date();
    $("#connection").className="online";
    $("#health").textContent="Live · "+now.toLocaleTimeString("en-GB",{timeZone:zone});
    $("#date").textContent=now.toLocaleDateString("en-GB",{timeZone:zone,day:"numeric",month:"short",year:"numeric"});
    if(changed) render();
    if(dialog.open) updateDetail?.();
  } catch(error) {
    if(activeRefresh!==controller) return;
    controller.abort();
    $("#connection").className="";
    $("#health").textContent="Offline · Retrying…";
    throw error;
  } finally {
    clearTimeout(timeout);
    if(activeRefresh===controller) {
      activeRefresh=null;
      if(!document.hidden) pollTimer=setTimeout(poll,3000);
    }
  }
}
function poll() {
  if(!document.hidden && !activeRefresh) refresh().catch(()=>{}); // Status is shown in the sidebar.
}
document.addEventListener("visibilitychange",()=>{
  clearTimeout(pollTimer);
  if(!document.hidden) poll();
});
window.addEventListener("online",poll);
function counts(t) {
  return (t.scans_in_today ?? 0)+" in · "+(t.scans_out_today ?? 0)+" out";
}
function ticketRow(t) {
  const initials=t.full_name.trim().split(/\s+/).slice(0,2).map(s=>s[0]).join("").toUpperCase();
  const color=[...t.pass_id].reduce((n,c)=>n+c.charCodeAt(0),0)%5;
  const bars=sponsors.length<=8?sponsors.map(s=>`<i class="${visited(t,s.bit)?"on":""}"></i>`).join(""):"";
  const encoding=t.face_job==="ready" && t.wristband_uid?"Sync band":
    ({queued:"Face queued",processing:"Encoding",ready:"Face ready",failed:"Encoding failed"})[t.face_job];
  const action=t.status==="FRESH"?"Show QR":t.status==="REGISTERED"?"Precheck":t.status==="PRECHECKED"?"Check in":"";
  return `<tr data-id="${esc(t.pass_id)}">
    <td><button class="person"><span class="avatar c${color}">${t.status==="FRESH"?"#":esc(initials)}</span>${t.status==="FRESH"?"Fresh ticket":esc(t.full_name)}</button></td>
    <td class="mono">${esc(t.pass_id)}</td>
    <td><span class="tier ${esc(t.tier)}">${esc(t.tier)}</span></td>
    <td><span class="badge ${esc(t.status)}">${esc(statuses[t.status]||t.status)}</span>${encoding?`<br><small>${esc(encoding)}</small>`:""}</td>
    <td class="center">${counts(t)}</td>
    <td><span class="visits">${bars}</span>${visits(t)} / ${sponsors.length}</td>
    <td class="end">${action && !t.wristband_uid?
      `<button class="${t.status==="FRESH"?"showQR":"advance"}" aria-label="${action} ${esc(t.pass_id)}">${action}${icon("right")}</button>`:icon("right")}</td></tr>`;
}
function render() {
  const isTickets=page==="Tickets", isEvents=page==="Event log";
  $("h1").textContent=page;
  $("#add").hidden=isEvents;
  $("#add").innerHTML=icon("plus")+(isTickets?"Add attendee":"Add sponsor");
  $("#metrics").hidden=$("#issue").hidden=$("#admission").hidden=!isTickets;
  $("#clear").hidden=!(search.value || $("#status").value || $("#tier").value);
  const admitted=tickets.filter(t=>t.status==="CHECKED_IN").length;
  $("#summary").textContent=admitted+" of "+tickets.length+" tickets checked in";
  $("#progress").max=tickets.length || 1;
  $("#progress").value=admitted;
  $("#metrics").innerHTML=[
    ["","Total tickets","ticket"], ["FRESH","Fresh","ticket"], ["REGISTERED","Registered","person"],
    ["PRECHECKED","Prechecked","scan"], ["CHECKED_IN","Checked in","check"]
  ].map(([value,label,glyph])=>{
    const n=value?tickets.filter(t=>t.status===value).length:tickets.length;
    return `<button class="stat" data-filter="${value}" aria-pressed="${$("#status").value===value}">
      <span>${label}<b>${n.toLocaleString()}</b></span><i>${icon(glyph)}</i></button>`;
  }).join("");
  $("#activity").hidden=!isTickets;
  $("#activity").textContent=`${tickets.reduce((n,t)=>n+(t.scans_in_today||0),0)} in · ${tickets.reduce((n,t)=>n+(t.scans_out_today||0),0)} out today · ${tickets.reduce((n,t)=>n+visits(t),0)} sponsor visits`;
  $("#status").hidden=$("#tier").hidden=!isTickets;
  search.placeholder=isTickets?"Search name, pass, code, CEI or band":"Search "+page.toLowerCase();
  search.setAttribute("aria-label",search.placeholder);
  const match=(...keys)=>keys.join(" ").toLowerCase().includes(search.value.trim().toLowerCase());
  let columns,rows,rowHtml;
  if(isTickets) {
    columns=["Attendee","Pass ID","Tier","Status","Scans today","Sponsors",""];
    rows=tickets.filter(t=>match(t.pass_id,t.ticket_code,t.cei_ref,t.full_name,t.wristband_uid)
      && (!$("#status").value || t.status===$("#status").value)
      && (!$("#tier").value || t.tier===$("#tier").value));
    rowHtml=ticketRow;
  } else if(isEvents) {
    columns=["Sequence","Event","Pass ID","Device","Bucharest time"];
    rows=events.filter(e=>match(e.event_type,e.pass_id,e.device_id));
    rowHtml=e=>`<tr><td>${e.seq}</td><td>${esc(e.event_type)}</td><td class="mono">${esc(e.pass_id)}</td><td>${esc(e.device_id)}</td>
      <td>${new Date(e.created_at*1000).toLocaleString("en-GB",{timeZone:zone})}</td></tr>`;
  } else {
    columns=["Sponsor","Bit position","Mask","Visitors",""];
    rows=sponsors.filter(s=>match(s.name));
    rowHtml=s=>`<tr><td>${esc(s.name)}</td><td>${s.bit}</td><td class="mono">0x${(1n<<BigInt(s.bit)).toString(16)}</td>
      <td>${tickets.filter(t=>visited(t,s.bit)).length}</td>
      <td class="end"><button class="danger" data-delete-sponsor="${s.bit}" aria-label="Remove ${esc(s.name)}">${icon("trash")}Remove</button></td></tr>`;
  }
  if(offset>=rows.length) offset=0;
  $("thead").innerHTML="<tr>"+columns.map(c=>`<th class="${c==="Scans today"?"center":""}">${c}</th>`).join("")+"</tr>";
  $("tbody").innerHTML=rows.slice(offset,offset+pageSize).map(rowHtml).join("") ||
    `<tr><td class="empty" colspan="${columns.length}">No results</td></tr>`;
  document.querySelectorAll("[data-delete-sponsor]").forEach(button=>{
    const sponsor=sponsors.find(s=>s.bit===Number(button.dataset.deleteSponsor));
    button.onclick=run(async()=>{
      if(!confirm(`Remove sponsor “${sponsor.name}”?\n\nThis clears its visits for every attendee. Quests and completions stay in the database. This cannot be undone.`)) return;
      await request(`/admin/sponsors/${sponsor.bit}?expected_name=${encodeURIComponent(sponsor.name)}`,"DELETE");
      await refresh();
      notify("Sponsor removed.");
    });
  });
  $("#prev").disabled=!offset;
  $("#next").disabled=offset+pageSize>=rows.length;
  $("#range").textContent=`${rows.length?offset+1:0}–${Math.min(offset+pageSize,rows.length)} of ${rows.length} ${isEvents?"recent events":page.toLowerCase()}`;
}
document.querySelectorAll("[data-page]").forEach(button=>button.onclick=()=>{
  $(".selected").classList.remove("selected");
  button.classList.add("selected");
  page=button.dataset.page;
  offset=0;
  search.value=$("#tier").value=$("#status").value="";
  render();
});
[search,$("#status"),$("#tier")].forEach(input=>input.oninput=()=>{offset=0;render();});
$("#metrics").onclick=event=>{
  const card=event.target.closest("[data-filter]");
  if(!card) return;
  $("#status").value=card.dataset.filter;
  if(!card.dataset.filter) search.value=$("#tier").value="";
  offset=0;
  render();
};
$("#clear").onclick=()=>{
  search.value=$("#tier").value=$("#status").value="";
  offset=0;
  render();
  search.focus();
};
$("#issue").onclick=()=>$("#seed").click();
document.addEventListener("keydown",event=>{
  if(event.key!=="/" || dialog.open || event.ctrlKey || event.metaKey ||
     event.target.matches("input,textarea,select")) return;
  event.preventDefault();
  search.select();
});
$("#prev").onclick=()=>{offset-=pageSize;render();};
$("#next").onclick=()=>{offset+=pageSize;render();};
$("#refresh").onclick=run(refresh);

function show(title,html) {
  updateDetail=null;
  URL.revokeObjectURL(qrURL);
  $("h2").textContent=title;
  $("#detail").innerHTML=html;
  notice.hidden=true;
  if(!dialog.open) dialog.showModal();
  dialog.scrollTop=0;
}
$("#close").onclick=()=>dialog.close();
dialog.onclose=()=>{updateDetail=null;URL.revokeObjectURL(qrURL);URL.revokeObjectURL(photoURL);$("#detail").replaceChildren();};
function formData(form) {
  const values=Object.fromEntries(new FormData(form));
  if(form.elements.guardian_verified) values.guardian_verified=form.elements.guardian_verified.checked;
  return values;
}
function simpleForm(title,html,label,save) {
  show(title,`<form>${html}<button class="primary">${label}</button></form>`);
  $("form").onsubmit=run(async event=>{
    const message=await save(formData(event.target));
    dialog.close();
    await refresh();
    notify(message);
  });
}
$("#seed").onclick=()=>simpleForm("Create demo tickets",`
  <label>Number of tickets<input type="number" name="count" value="10" min="1" max="500" required></label>
  <label>Ticket type<select name="stage">${options({FRESH:"Fresh · New attendee",MIXED:"Mix of all three stages",...stages})}</select></label>
  <p>Fresh creates new, unassigned QR tickets every time. Check the guest’s ID first, then scan the QR when prompted.</p>
  <p>Other types create sample attendees starting at DEMO-0001. Existing tickets are preserved.</p>`,"Create tickets",async data=>{
    const r=await request("/admin/seed","POST",{count:Number(data.count),stage:data.stage});
    if(data.stage==="FRESH") {
      page="Tickets";
      document.querySelector('[data-page="Tickets"]').click();
      $("#status").value="FRESH";
      return `Added ${r.added} fresh tickets. Open one to generate its QR.`;
    }
    return `Added ${r.added} demo passes. Skipped ${r.skipped} existing passes.`;
  });
function attendeeFields(ticket) {
  const choices={...statuses};
  delete choices.FRESH;
  if(ticket.wristband_uid) {
    delete choices.REGISTERED;
    delete choices.PRECHECKED;
  } else if(!["PRECHECKED","CHECKED_IN"].includes(ticket.status)) {
    delete choices.CHECKED_IN;
  }
  const cei=`<label>CEI reference<input name="cei_ref" maxlength="128" placeholder="Optional"></label>`;
  return `<label>Full name<input name="full_name" value="${esc(ticket.full_name)}" maxlength="128" required></label>
    <div class="fields">
      ${ticket.pass_id?`<label>Status<select name="status">${options(choices,ticket.status)}</select></label>`
        :'<label>Date of birth<input name="dob" type="date" required></label>'}
      <label>Tier<select name="tier">${options(tiers,ticket.tier)}</select></label>
    </div>
    ${ticket.pass_id?(ticket.cei_ref?"":cei):`<div class="fields">
      <label>Ticket code<input name="ticket_code" maxlength="128" placeholder="Auto-generated"></label>${cei}
    </div>`}
    <div id="bandEntry" hidden>
      <label for="uid">Wristband UID</label>
      <div class="line"><input id="uid" name="wristband_uid" maxlength="64" required disabled placeholder="Scan or enter UID">
        <button type="button" class="secondary" id="demoBand">Use demo UID</button></div>
      <p>Links the band in the database. Use the Android gate to write a physical band.</p>
    </div>
    <div class="checks"><label><input type="checkbox" name="guardian_verified" ${ticket.guardian_verified?"checked":""}>Guardian verified (ages 15–17)</label></div>`;
}
function setupBand(form,ticket={}) {
  const hints={
    REGISTERED:"Ticket issued. Precheck this attendee before gate entry.",
    PRECHECKED:"Ready for a wristband at the gate, subject to age and guardian checks.",
    CHECKED_IN:"Record an attendee who already has a wristband."
  };
  function update() {
    const status=form.elements.status.value;
    const binding=status==="CHECKED_IN" && !ticket.wristband_uid;
    $("#bandEntry").hidden=$("#uid").disabled=!binding;
    if($("#stageHint")) $("#stageHint").textContent=hints[status];
    if($("#saveEdit")) $("#saveEdit").textContent=binding?"Check in":
      status==="PRECHECKED" && ticket.status==="REGISTERED"?"Precheck attendee":"Save ticket";
  }
  form.querySelectorAll('[name="status"]').forEach(input=>input.onchange=update);
  $("#demoBand").onclick=()=>{
    const bytes=crypto.getRandomValues(new Uint8Array(6));
    $("#uid").value="04"+Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("").toUpperCase();
  };
  update();
}
function addAttendee(status="PRECHECKED",tier="GA",again=false) {
  show("Add attendee",`<form id="create" autocomplete="off">
    <div class="stages" role="radiogroup" aria-label="Admission status">
      ${Object.entries(stages).map(([v,label])=>`<label>
        <input type="radio" name="status" value="${v}" ${v===status?"checked":""}><span>${label}</span>
      </label>`).join("")}
    </div>
    <p id="stageHint" aria-live="polite"></p>
    ${attendeeFields({tier})}
    <div class="line block"><div class="checks"><label><input type="checkbox" id="again" ${again?"checked":""}>Add another</label></div>
      <button class="primary">${icon("plus")}Add attendee</button></div>
  </form>`);
  const form=$("#create");
  setupBand(form);
  form.elements.full_name.focus();
  form.onsubmit=run(async()=>{
    const data=formData(form), repeat=$("#again").checked;
    const {ticket}=await request("/admin/tickets","POST",data);
    if(form.isConnected) {
      if(repeat) addAttendee(data.status,data.tier,true);
      else dialog.close();
    }
    const message=`${ticket.full_name} · ${ticket.pass_id} · ${ticket.ticket_code} · ${stages[ticket.status]}`;
    try { await refresh(); }
    catch { return notify(message+" saved. Refresh the list.",true); }
    if(page==="Tickets" && !repeat) {
      search.value=$("#tier").value=$("#status").value="";
      const index=tickets.findIndex(t=>t.pass_id===ticket.pass_id);
      offset=Math.floor(Math.max(index,0)/pageSize)*pageSize;
      render();
      const row=$('tr[data-id="'+ticket.pass_id+'"]');
      row?.classList.add("added");
      row?.scrollIntoView({block:"nearest"});
    }
    notify(message);
  });
}
$("#add").onclick=()=>{
  if(page==="Sponsors") return simpleForm("Add sponsor",`
    <label>Sponsor name<input required maxlength="80" name="name"></label>
    <p>The next available bit will be assigned to this sponsor.</p>`,"Add sponsor",async data=>{
      await request("/admin/sponsors","POST",data);
      return "Sponsor added.";
    });
  addAttendee(stages[$("#status").value]?$("#status").value:"PRECHECKED",$("#tier").value||"GA");
};

function artifactControls(type,exists) {
  return `<div class="actions" id="${type}">
    <button class="secondary upload">${exists?"Replace":"Upload"}</button>
    ${exists?'<button class="secondary download">Download</button><button class="danger remove">Remove</button>':""}
  </div>`;
}
function ticketDetail(t,advance=false) {
  const base="/admin/tickets/"+encodeURIComponent(t.pass_id);
  show(t.pass_id,`
    <div class="block">
      <div class="line"><h3>Ticket QR</h3>
        <button id="generateQR" class="secondary">Generate QR</button>
      </div>
      <div id="ticketQR" hidden>
        <img alt="Ticket QR code">
        <p>${esc(t.ticket_code)}</p>
        <a download="${esc(t.pass_id)}.png">Download PNG</a>
      </div>
    </div>
    <p id="ticketUpdate" role="status" hidden></p>
    <form id="edit" autocomplete="off"></form>
    <div class="line block"><h3>Scans today · <span id="scans">${counts(t)}</span></h3></div>
    <div class="block"><div class="line"><h3>Sponsor visits</h3><code id="bitmap">0x${t.sponsor_hex}</code></div>
      <div class="checks">${sponsors.map(s=>`<label><input type="checkbox" data-bit="${s.bit}" ${visited(t,s.bit)?"checked":""}>${esc(s.name)}</label>`).join("") || "<p>Add a sponsor to start tracking visits.</p>"}</div>
    </div>
    <div class="block"><h3>ID thumbnail</h3>
      <p>Upload a cropped portrait up to 8 MiB. Stored as JPEG XL, up to 256 × 256 px.</p>
      <img id="photo" alt="ID thumbnail" hidden>
      <input type="file" id="imageFile" aria-label="Select portrait" accept="image/jpeg,image/png,image/webp,.jxl">
      ${artifactControls("thumbnail",t.has_thumbnail)}
    </div>
    <div class="block"><h3>Face fingerprint · 512D INT5</h3>
      <p id="fingerStatus">${t.face_prechecked?"Photo and face embedding ready for check-in":t.has_fingerprint?"Stored · 320 bytes":"No fingerprint stored"}</p>
      <p id="encodingStatus" role="status"></p>
      <button type="button" class="secondary" id="queueFace">Queue face encoding</button>
      <textarea id="values" aria-label="Fingerprint values" rows="3" placeholder="Paste 512 integers from -16 to 15 as JSON, CSV or plain text"></textarea>
      ${artifactControls("fingerprint",t.has_fingerprint)}
    </div>`);
  $("#generateQR").onclick=run(async()=>{
    const panel=$("#ticketQR");
    const data=await request(base+"/qr.png","GET",null,true);
    if(!panel.isConnected) return;
    qrURL=URL.createObjectURL(data);
    panel.querySelector("img").src=qrURL;
    panel.querySelector("a").href=qrURL;
    panel.hidden=false;
    $("#generateQR").hidden=true;
  });
  if(t.status==="FRESH") {
    const form=$("#edit");
    form.innerHTML=`<p>Unassigned · Check the ID first, then scan this QR when prompted.</p>
      <button type="button" class="danger" id="deleteUser">Remove fresh ticket</button>`;
    while(form.nextElementSibling) form.nextElementSibling.remove();
    $("#deleteUser").onclick=run(async()=>{
      if(!confirm("Remove this unassigned ticket?")) return;
      await request(base+"?expected_created_at="+t.created_at+"&fresh_only=true","DELETE");
      dialog.close();
      await refresh();
    });
    updateDetail=()=>{
      const current=tickets.find(row=>row.pass_id===t.pass_id);
      if(!current) dialog.close();
      else if(current.status!=="FRESH") ticketDetail(current);
    };
    return;
  }
  function showEncoding(row) {
    const button=$("#queueFace");
    const states={
      queued:"Queued · Open check-in on a phone with the face models.",
      processing:"Encoding on a gate device…",
      failed:"Encoding failed. Check that the portrait shows one clear face.",
      ready:row.wristband_uid?"Ready · Use Repair wristband on the phone to sync the band.":"Ready for wristband issuance."
    };
    $("#encodingStatus").textContent=row.face_bound?"Encrypted face linked to band":states[row.face_job]||"";
    $("#fingerStatus").textContent=row.face_prechecked?"Photo and face embedding ready":row.has_fingerprint?"Stored · 320 bytes":"No fingerprint stored";
    button.hidden=!row.has_thumbnail || row.face_bound || row.face_job==="ready" ||
      (row.face_prechecked && row.band_state!=="ACTIVE") ||
      !["REGISTERED","PRECHECKED","CHECKED_IN"].includes(row.status) ||
      ["queued","processing"].includes(row.face_job);
    button.textContent=row.face_prechecked?"Queue saved embedding for band":row.face_job==="failed"?"Retry face encoding":"Queue face encoding";
  }
  showEncoding(t);
  $("#queueFace").onclick=run(async()=>{
    if(!confirm("Has this guest consented to using their saved portrait for face encoding and wristband sync?")) return;
    const queued=await request(base+"/queue-face","POST",{consent:true});
    await refresh();
    notify(queued.ready?"Ready to sync the wristband.":"Face encoding queued.");
  });
  const sponsorNames=sponsors.map(s=>[s.bit,s.name]);
  updateDetail=()=>{
    const current=tickets.find(row=>row.pass_id===t.pass_id);
    const warning=$("#ticketUpdate");
    const sponsorChange=JSON.stringify(sponsorNames)!==JSON.stringify(sponsors.map(s=>[s.bit,s.name]));
    const edited=current && ["full_name","status","tier","guardian_verified","wristband_uid","band_state","checked_in_at"]
      .some(key=>current[key]!==t[key]);
    warning.hidden=Boolean(current && !edited && !sponsorChange);
    warning.textContent=!current?"This ticket was removed. Close this window.":
      "Details changed elsewhere. Reopen this ticket before editing.";
    $("#saveEdit").disabled=!current || edited;
    if($("#resetCheckin")) $("#resetCheckin").hidden=!current || edited;
    if(!current) return;
    showEncoding(current);
    $("#scans").textContent=counts(current);
    $("#bitmap").textContent="0x"+current.sponsor_hex;
    if(!sponsorChange) document.querySelectorAll("[data-bit]").forEach(box=>{
      if(!box.disabled) box.checked=visited(current,Number(box.dataset.bit));
    });
  };
  function showEdit() {
    $("#edit").innerHTML=`
      <p>${esc(t.ticket_code)}${t.cei_ref?" · "+esc(t.cei_ref):""} · Born ${esc(t.dob)}</p>
      ${t.wristband_uid?`<p>Band ${esc(t.wristband_uid)} · ${esc(t.band_state)}
        ${t.checked_in_at?" · Checked in "+new Date(t.checked_in_at*1000).toLocaleString("en-GB",{timeZone:zone}):""}</p>`:""}
      ${t.status==="CHECKED_IN"?`<button type="button" class="secondary" id="resetCheckin">Reset to Prechecked</button>`:""}
      ${attendeeFields(t)}
      <div class="line"><button type="button" class="danger" id="deleteUser">${icon("trash")}Remove user</button>
        <button class="primary" id="saveEdit">Save ticket</button></div>`;
    if($("#resetCheckin")) $("#resetCheckin").onclick=run(async()=>{
      const band=t.wristband_uid?`Unlink band ${t.wristband_uid} on the server. Its NFC data will remain until you clear it in Gate.`:"Clear the check-in time.";
      if(!confirm(`Reset ${t.full_name} (${t.pass_id}) to Prechecked?\n\n${band} The ticket, ID, photo, embedding, scan history and sponsor visits will stay on file.`)) return;
      await request(base+"/reset-checkin","POST",{
        expected_wristband_uid:t.wristband_uid,expected_checked_in_at:t.checked_in_at
      });
      dialog.close();
      await refresh();
      notify("Reset to Prechecked. Refresh offline scanners before testing.");
    });
    $("#deleteUser").onclick=removeUser;
    setupBand($("#edit"),t);
  }
  const removeUser=run(async()=>{
    if(!confirm(`Remove ${t.full_name} (${t.pass_id})?\n\nThis permanently deletes their ticket, wristband link, ID thumbnail, face fingerprint, scans, sponsor visits and quest completions. Linked events lose their user details.`)) return;
    await request(base+"?expected_created_at="+t.created_at,"DELETE");
    dialog.close();
    await refresh();
    notify("User and ticket removed.");
  });
  showEdit();
  if(advance) {
    const status=$("#edit").elements.status;
    status.value=t.status==="REGISTERED"?"PRECHECKED":"CHECKED_IN";
    status.dispatchEvent(new Event("change"));
    if(status.value==="CHECKED_IN") $("#uid").focus();
  }
  $("#edit").onsubmit=run(async event=>{
    const changes=formData(event.target);
    await request(base,"PUT",{...changes,expected_status:t.status});
    await refresh();
    if(!event.target.isConnected) return;
    const saved=tickets.find(row=>row.pass_id===t.pass_id);
    if(!saved) return dialog.close();
    t=saved;
    showEdit();
    updateDetail();
    notify(`${t.full_name} · ${statuses[t.status]} saved.`);
  });
  document.querySelectorAll("[data-bit]").forEach(box=>{
    const sponsor=sponsors.find(s=>s.bit===Number(box.dataset.bit));
    box.onchange=async()=>{
      box.disabled=true;
      try {
        const result=await request(base+"/sponsors/"+box.dataset.bit,"PUT",
          {visited:box.checked,expected_name:sponsor.name});
        $("#bitmap").textContent="0x"+result.sponsor_hex;
        t.sponsor_hex=result.sponsor_hex;
        const row=tickets.find(row=>row.pass_id===t.pass_id);
        if(row) row.sponsor_hex=result.sponsor_hex;
        render();
      } catch(error) {box.checked=!box.checked;notify(error.message,true);}
      finally { box.disabled=false; }
    };
  });
  async function preview() {
    const img=$("#photo");
    URL.revokeObjectURL(photoURL);
    img.hidden=true;
    if(t.has_thumbnail) {
      const data=await request(base+"/thumbnail?preview=true","GET",undefined,true);
      if(!img.isConnected) return;
      photoURL=URL.createObjectURL(data);
      img.src=photoURL;
      img.hidden=false;
    }
  }
  function bindArtifact(type) {
    const isPhoto=type==="thumbnail", path=base+"/"+type, controls=$("#"+type);
    async function changed(exists) {
      t["has_"+type]=exists;
      controls.outerHTML=artifactControls(type,exists);
      bindArtifact(type);
      if(isPhoto) { $("#imageFile").value=""; await preview(); }
      else {
        $("#values").value="";
        $("#fingerStatus").textContent=exists?"Stored · 320 bytes":"No fingerprint stored";
      }
      await refresh();
      notify(exists?"Saved.":"Removed.");
    }
    controls.querySelector(".upload").onclick=run(async()=>{
      let body;
      if(isPhoto) {
        body=$("#imageFile").files[0];
        if(!body) throw new Error("Select a portrait first.");
      } else {
        const raw=$("#values").value.trim();
        const values=raw.startsWith("[")?JSON.parse(raw):raw.split(/[,\s]+/).map(Number);
        if(!Array.isArray(values)||values.length!==512||!values.every(v=>Number.isInteger(v)&&v>=-16&&v<=15))
          throw new Error("Enter exactly 512 signed integers from -16 to 15.");
        body={values};
      }
      await request(path,"PUT",body);
      await changed(true);
    });
    if(!controls.querySelector(".download")) return;
    controls.querySelector(".download").onclick=run(async()=>{
      const file=await request(path,"GET",undefined,isPhoto);
      const link=document.createElement("a");
      link.href=URL.createObjectURL(isPhoto?file:new Blob([JSON.stringify(file.values)],{type:"application/json"}));
      link.download=t.pass_id+(isPhoto?".jxl":".json");
      link.click();
      setTimeout(()=>URL.revokeObjectURL(link.href),10000);
    });
    controls.querySelector(".remove").onclick=run(async()=>{
      if(!confirm("Remove the stored "+type+" for "+t.pass_id+"?")) return;
      await request(path,"DELETE");
      await changed(false);
    });
  }
  bindArtifact("thumbnail");
  bindArtifact("fingerprint");
  run(preview)();
}
$("tbody").onclick=event=>{
  const tr=event.target.closest("[data-id]");
  if(!tr) return;
  ticketDetail(tickets.find(ticket=>ticket.pass_id===tr.dataset.id),Boolean(event.target.closest(".advance")));
  if(event.target.closest(".showQR")) $("#generateQR")?.click();
};
poll();
