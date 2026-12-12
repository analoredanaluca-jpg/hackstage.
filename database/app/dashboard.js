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
  trash:"M3 6h18M9 6V3h6v3m-10 0 1 15h12l1-15M10 10v7m4-7v7",
  check:"M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M8 12l3 3 5-6",
  scan:"M3 8V3h5m8 0h5v5m0 8v5h-5m-8 0H3v-5m0-4h18M8 8v8m4-8v8m4-8v8"
};
function icon(name) {
  return `<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[name]}"/></svg>`;
}
document.querySelectorAll("[data-icon]").forEach(i => i.outerHTML=icon(i.dataset.icon));
const statuses = { PRECHECKED:"Prechecked", CHECKED_IN:"Checked in", BLOCKED:"Blocked", REFUNDED:"Refunded" };
const tiers = { GA:"GA", VIP:"VIP", BACKSTAGE:"Backstage" };
const dialog = $("dialog"), notice = $("#notice"), search = $("#query");
const zone = "Europe/Bucharest";
let tickets=[], sponsors=[], events=[], page="Tickets", offset=0, noticeTimer, photoURL;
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
async function request(path, method="GET", body, binary=false) {
  const headers={"X-Festival-Admin":"1"};
  if(body && !(body instanceof Blob)) {
    headers["Content-Type"]="application/json";
    body=JSON.stringify(body);
  }
  const response=await fetch(path,{method,headers,body,cache:"no-store"});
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

async function refresh() {
  try {
    [tickets,sponsors,events]=await Promise.all(["/api/tickets","/admin/sponsors","/admin/events"].map(url=>request(url)));
    $("#connection").className="online";
    $("#health").textContent="Database connected";
    $("#date").textContent=new Date().toLocaleDateString("en-GB",{timeZone:zone,day:"numeric",month:"short",year:"numeric"});
    render();
  } catch(error) {
    $("#connection").className="";
    $("#health").textContent="Connection failed";
    throw error;
  }
}
function ticketRow(t) {
  const initials=t.full_name.trim().split(/\s+/).slice(0,2).map(s=>s[0]).join("").toUpperCase();
  const color=[...t.pass_id].reduce((n,c)=>n+c.charCodeAt(0),0)%5;
  const bars=sponsors.length<=8?sponsors.map(s=>`<i class="${visited(t,s.bit)?"on":""}"></i>`).join(""):"";
  return `<tr data-id="${esc(t.pass_id)}">
    <td><button class="person"><span class="avatar c${color}">${esc(initials)}</span>${esc(t.full_name)}</button></td>
    <td class="mono">${esc(t.pass_id)}</td>
    <td><span class="tier ${esc(t.tier)}">${esc(t.tier)}</span></td>
    <td><span class="badge ${esc(t.status)}">${esc(statuses[t.status]||t.status)}</span></td>
    <td class="center">${t.scans_today}</td>
    <td><span class="visits">${bars}</span>${visits(t)} / ${sponsors.length}</td>
    <td class="end">${icon("right")}</td></tr>`;
}
function render() {
  const isTickets=page==="Tickets", isEvents=page==="Event log";
  $("h1").textContent=page;
  $("#add").hidden=isEvents;
  $("#add").innerHTML=icon("plus")+(isTickets?"New ticket":"Add sponsor");
  $("#metrics").hidden=!isTickets;
  $("#metrics").innerHTML=[
    ["Total tickets",tickets.length,"ticket"],
    ["Checked in",tickets.filter(t=>t.status==="CHECKED_IN").length,"check"],
    ["Scans today",tickets.reduce((n,t)=>n+t.scans_today,0),"scan"],
    ["Sponsor visits",tickets.reduce((n,t)=>n+visits(t),0),"store"]
  ].map(([label,n,glyph])=>`<div class="stat"><div>${label}<b>${n.toLocaleString()}</b></div><span>${icon(glyph)}</span></div>`).join("");
  $("#status").hidden=$("#tier").hidden=!isTickets;
  search.placeholder=isTickets?"Search name, pass ID, code or CEI":"Search "+page.toLowerCase();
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
$("#prev").onclick=()=>{offset-=pageSize;render();};
$("#next").onclick=()=>{offset+=pageSize;render();};
$("#refresh").onclick=run(refresh);

function show(title,html) {
  $("h2").textContent=title;
  $("#detail").innerHTML=html;
  notice.hidden=true;
  if(!dialog.open) dialog.showModal();
  dialog.scrollTop=0;
}
$("#close").onclick=()=>dialog.close();
dialog.onclose=()=>{URL.revokeObjectURL(photoURL);$("#detail").replaceChildren();};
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
$("#seed").onclick=()=>simpleForm("Seed demo tickets",`
  <p>Create synthetic passes with sample JPEG XL avatars, random INT5 values, scan counts and sponsor visits.</p>
  <label>Number of demo passes<input type="number" name="count" value="10" min="1" max="500" required></label>
  <p>Starts at DEMO-0001. Existing passes and edits are preserved.</p>`,"Seed data",async data=>{
    const r=await request("/admin/seed","POST",{count:Number(data.count)});
    return `Added ${r.added} demo passes. Skipped ${r.skipped} existing passes.`;
  });
function commonFields(ticket={}) {
  return `<label>Full name<input name="full_name" value="${esc(ticket.full_name)}" maxlength="128" required></label>
    <div class="fields">
    <label>Tier<select name="tier">${options(tiers,ticket.tier)}</select></label>
    ${ticket.pass_id?`<label>Status<select name="status">${options(statuses,ticket.status)}</select></label>`
      :'<label>Date of birth<input name="dob" type="date" required></label>'}</div>
    <div class="checks"><label><input type="checkbox" name="guardian_verified" ${ticket.guardian_verified?"checked":""}>Guardian verified</label></div>`;
}
$("#add").onclick=()=>{
  if(page==="Sponsors") return simpleForm("Add sponsor",`
    <label>Sponsor name<input required maxlength="80" name="name"></label>
    <p>The next available bit will be assigned to this sponsor.</p>`,"Add sponsor",async data=>{
      await request("/admin/sponsors","POST",data);
      return "Sponsor added.";
    });
  simpleForm("New ticket",`${commonFields()}
    <label>CEI reference<input name="cei_ref" required></label>
    <label>Ticket code<input name="ticket_code" placeholder="Generate automatically"></label>`,
    "Create ticket",async data=>{
      const result=await request("/api/tickets/register","POST",data);
      if(!result.created) throw new Error("CEI already registered to "+result.ticket.pass_id);
      return "Created "+result.ticket.pass_id;
    });
};

function artifactControls(type,exists) {
  return `<div class="actions" id="${type}">
    <button class="secondary upload">${exists?"Replace":"Upload"}</button>
    ${exists?'<button class="secondary download">Download</button><button class="danger remove">Remove</button>':""}
  </div>`;
}
function ticketDetail(t) {
  const base="/admin/tickets/"+encodeURIComponent(t.pass_id);
  show(t.pass_id,`
    <p>${esc(t.ticket_code)} · ${esc(t.cei_ref)} · Born ${esc(t.dob)}${t.wristband_uid?" · Band "+esc(t.wristband_uid):""}</p>
    <form id="edit">${commonFields(t)}
      <div class="line"><button type="button" class="danger" id="deleteUser">${icon("trash")}Remove user</button>
        <button class="primary">Save ticket</button></div>
    </form>
    <div class="line block"><h3>Scans today · <span id="scans">${t.scans_today}</span></h3>
      <button id="validate" class="secondary">${icon("scan")}Record scan</button></div>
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
      <p id="fingerStatus">${t.has_fingerprint?"Stored · 320 bytes":"No fingerprint stored"}</p>
      <textarea id="values" aria-label="Fingerprint values" rows="3" placeholder="Paste 512 integers from -16 to 15 as JSON, CSV or plain text"></textarea>
      ${artifactControls("fingerprint",t.has_fingerprint)}
    </div>`);
  $("#deleteUser").onclick=run(async()=>{
    if(!confirm(`Remove ${t.full_name} (${t.pass_id})?\n\nThis permanently deletes their ticket, wristband link, ID thumbnail, face fingerprint, scans, sponsor visits and quest completions. Linked events lose their user details.`)) return;
    await request(base+"?expected_created_at="+t.created_at,"DELETE");
    dialog.close();
    await refresh();
    notify("User and ticket removed.");
  });
  $("#edit").onsubmit=run(async event=>{
    const changes=formData(event.target);
    await request(base,"PUT",changes);
    t.full_name=changes.full_name;
    await refresh();
    notify("Ticket saved.");
  });
  $("#validate").onclick=run(async()=>{
    const r=await request("/api/validate","POST",{query:t.pass_id});
    $("#scans").textContent=r.ticket.scans_today;
    await refresh();
    notify("Scan recorded. "+r.reason);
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
        row.sponsor_hex=result.sponsor_hex;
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
  if(tr) ticketDetail(tickets.find(ticket=>ticket.pass_id===tr.dataset.id));
};
run(refresh)();
