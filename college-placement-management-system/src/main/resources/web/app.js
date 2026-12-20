"use strict";
const $=id=>document.getElementById(id);
let user,currentScreen;
const node=(tag,text,className)=>{const e=document.createElement(tag);if(text!==undefined)e.textContent=text;if(className)e.className=className;return e;};
function flash(text,ok=false){const e=$("message");e.textContent=text;e.className="alert"+(ok?" ok":"");e.hidden=false;window.scrollTo({top:0,behavior:"smooth"});}
function clearMessage(){$("message").hidden=true;}
async function api(path,data){
 const opt=data===undefined?{}:{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body:new URLSearchParams(data)};
 const res=await fetch("/api/"+path,opt);const result=await res.json();
 if(!res.ok)throw new Error(result.error||"Request failed.");return result;
}
function table(target,headers,rows){
 const container=$(target);container.replaceChildren();if(!rows.length){container.append(node("p","No records yet.","empty"));return;}
 const t=node("table"),head=node("thead"),tr=node("tr");headers.forEach(h=>tr.append(node("th",h)));head.append(tr);t.append(head);
 const body=node("tbody");rows.forEach(row=>{const line=node("tr");row.forEach(value=>{const cell=node("td");if(value instanceof HTMLElement)cell.append(value);else cell.textContent=value??"—";line.append(cell);});body.append(line);});t.append(body);container.append(t);
}
function button(label,onClick,cl="secondary small"){const b=node("button",label,cl);b.type="button";b.addEventListener("click",onClick);return b;}
function fill(form,data){Object.entries(data).forEach(([key,value])=>{const field=form.elements.namedItem(key);if(field)field.value=value??"";});}
function authTab(register){$("register-form").hidden=!register;$("login-form").hidden=register;$("register-tab").classList.toggle("active",register);$("login-tab").classList.toggle("active",!register);}
$("login-tab").onclick=()=>authTab(false);$("register-tab").onclick=()=>authTab(true);
function bindForm(id,fn){$(id).addEventListener("submit",async e=>{e.preventDefault();clearMessage();const b=e.currentTarget.querySelector("button");b.disabled=true;try{await fn(new FormData(e.currentTarget));}catch(ex){flash(ex.message);}finally{b.disabled=false;}});}
bindForm("login-form",async f=>{await api("login",f);await start();});
bindForm("register-form",async f=>{await api("register",f);await start();flash("Student account created.",true);});
$("logout").onclick=async()=>{try{await api("logout",{});location.reload();}catch(e){flash(e.message);}};
async function start(){
 user=await api("me");$("auth").hidden=true;$("portal").hidden=false;$("head-actions").hidden=false;
 $("user-label").textContent=user.name;$("portal-role").textContent=user.role==="ADMIN"?"Placement administration":"Student dashboard";$("welcome").textContent="Welcome, "+user.name;
 const nav=user.role==="ADMIN"?[["company-screen","Companies"],["job-screen","Job openings"],["students-screen","Students"],["applications-screen","Applications"]]:[["student-home","Opportunities"],["profile-screen","My profile"],["applications-screen","My applications"]];
 $("nav").replaceChildren(...nav.map(([s,t])=>button(t,()=>show(s),"")));
 await show(nav[0][0]);
}
async function show(screen){
 currentScreen=screen;clearMessage();document.querySelectorAll(".screen").forEach(e=>e.hidden=e.id!==screen);
 const buttons=[...$("nav").children];const order=user.role==="ADMIN"?["company-screen","job-screen","students-screen","applications-screen"]:["student-home","profile-screen","applications-screen"];
 buttons.forEach((b,i)=>b.classList.toggle("active",order[i]===screen));
 try{switch(screen){
  case "student-home":await loadJobs();break;
  case "profile-screen":fill($("profile-form"),await api("profile"));break;
  case "applications-screen":await loadApplications();break;
  case "company-screen":await loadCompanies();break;
  case "job-screen":await adminJobs();break;
  case "students-screen":await loadStudents();break;
 }}catch(e){flash(e.message);}
}
async function loadJobs(){
 const [jobs,apps]=await Promise.all([api("jobs"),api("applications")]);$("eligible-count").textContent=jobs.filter(j=>j.eligible&&!j.applied).length;
 $("applied-count").textContent=apps.length;$("selected-count").textContent=apps.filter(a=>a.status==="SELECTED").length;$("job-cards").replaceChildren();
 if(!jobs.length){$("job-cards").append(node("p","No openings have been published.","empty"));return;}
 for(const j of jobs){
  const card=node("article",undefined,"panel job"),top=node("div",undefined,"job-header"),titles=node("div");
  titles.append(node("h3",j.title),node("div",j.company+" · "+j.location,"muted"));top.append(titles,node("span",j.applied?"Applied":j.eligible?"Eligible":"Not eligible","tag "+(j.eligible?"good":"bad")));
  const details=node("div",undefined,"job-detail");details.append(node("span","₹"+Number(j.ctc_lpa).toFixed(2)+" LPA"),node("span","Min CGPA "+j.min_cgpa),node("span","Backlogs ≤ "+j.max_backlogs),node("span",j.branch+" · "+j.graduation_year));
  const foot=node("footer");foot.append(node("span","Deadline: "+j.deadline,"muted"));
  const apply=button(j.applied?"Applied":"Apply now",async()=>{try{await api("apply",{job_id:j.id});await loadJobs();flash("Application submitted.",true);}catch(e){flash(e.message);}},"");apply.disabled=!j.eligible||j.applied;foot.append(apply);
  card.append(top,details,node("p",j.description,"description"),foot);$("job-cards").append(card);
 }
}
bindForm("profile-form",async f=>{await api("profile",f);flash("Academic profile updated.",true);});
async function loadApplications(){
 const a=await api("applications"),admin=user.role==="ADMIN";$("applications-title").textContent=admin?"Student applications":"My applications";
 table("applications-table",admin?["Student","Roll number","CGPA","Company","Job","Status","Update"]:["Company","Job","Applied on","Status"],
  a.map(r=>{
  if(!admin)return[r.company,r.title,String(r.applied_at).slice(0,10),node("span",r.status,"tag")];
  const s=node("select");s.setAttribute("aria-label","Update status for "+r.student);["APPLIED","SHORTLISTED","INTERVIEW","SELECTED","REJECTED"].forEach(v=>{const o=node("option",v);o.value=v;s.append(o);});s.value=r.status;
  const actions=node("div",undefined,"form-actions");actions.append(s,button("Save",async()=>{try{await api("admin/status",{id:r.id,status:s.value});await loadApplications();flash("Application status updated.",true);}catch(e){flash(e.message);}}));
  return [r.student,r.roll_no,r.cgpa,r.company,r.title,node("span",r.status,"tag"),actions];
 }));
}
async function loadCompanies(){
 const companies=await api("admin/companies");table("companies-table",["Company","Location","Action"],companies.map(c=>[c.name,c.location,button("Edit",()=>{fill($("company-form"),c);$("company-title").textContent="Edit company";})]));return companies;
}
$("company-reset").onclick=()=>{$("company-form").reset();$("company-title").textContent="Add company";};
bindForm("company-form",async f=>{await api("admin/companies",f);$("company-reset").click();await loadCompanies();flash("Company saved.",true);});
async function adminJobs(){
 const [companies,jobs]=await Promise.all([api("admin/companies"),api("jobs")]);const select=$("job-form").elements.company_id,old=select.value;select.replaceChildren();
 for(const c of companies){const o=node("option",c.name);o.value=c.id;select.append(o);}if(companies.some(c=>String(c.id)===old))select.value=old;
 table("jobs-table",["Company","Opening","CGPA","CTC (LPA)","Deadline","Action"],jobs.map(j=>[j.company,j.title,j.min_cgpa,j.ctc_lpa,j.deadline,button("Edit",async()=>{try{fill($("job-form"),await api("admin/job-detail?id="+j.id));$("job-title").textContent="Edit opening";}catch(e){flash(e.message);}})]));
}
$("job-reset").onclick=()=>{$("job-form").reset();$("job-title").textContent="Post opening";};
bindForm("job-form",async f=>{await api("admin/jobs",f);$("job-reset").click();await adminJobs();flash("Job opening saved.",true);});
async function loadStudents(){const s=await api("admin/students");table("students-table",["Name","Email","Roll number","Branch","CGPA","Backlogs","Graduation"],s.map(r=>[r.name,r.email,r.roll_no,r.branch,r.cgpa,r.backlogs,r.graduation_year]));}
start().catch(()=>{});
