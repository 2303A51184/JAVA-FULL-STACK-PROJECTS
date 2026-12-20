"use strict";
const $=id=>document.getElementById(id), fmt=new Intl.NumberFormat("en-IN",{style:"currency",currency:"INR"});
const node=(tag,text,className)=>{const e=document.createElement(tag);if(text!==undefined)e.textContent=text;if(className)e.className=className;return e;};
const today=()=>{const d=new Date();return [d.getFullYear(),String(d.getMonth()+1).padStart(2,"0"),String(d.getDate()).padStart(2,"0")].join("-");};
function flash(text,ok=false){const e=$("message");e.textContent=text;e.className="alert"+(ok?" ok":"");e.hidden=false;window.scrollTo({top:0,behavior:"smooth"});}
function clearMessage(){$("message").hidden=true;}
async function api(path,data){const options=data===undefined?{}:{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded"},body:new URLSearchParams(data)};const response=await fetch("/api/"+path,options), result=await response.json();if(!response.ok)throw new Error(result.error||"Request failed.");return result;}
function bindForm(id,fn){$(id).addEventListener("submit",async e=>{e.preventDefault();clearMessage();const b=e.currentTarget.querySelector("button");b.disabled=true;try{await fn(new FormData(e.currentTarget));}catch(ex){flash(ex.message);}finally{b.disabled=false;}});}
function button(label,action,cl="secondary small"){const b=node("button",label,cl);b.type="button";b.onclick=action;return b;}
function authTab(register){$("register-form").hidden=!register;$("login-form").hidden=register;$("register-tab").classList.toggle("active",register);$("login-tab").classList.toggle("active",!register);}
$("login-tab").onclick=()=>authTab(false);$("register-tab").onclick=()=>authTab(true);
bindForm("login-form",async f=>{await api("login",f);await start();});
bindForm("register-form",async f=>{await api("register",f);await start();flash("Account created.",true);});
$("logout").onclick=async()=>{try{await api("logout",{});location.reload();}catch(e){flash(e.message);}};
function resetEditor(){$("transaction-form").reset();$("transaction-form").elements.id.value="";$("transaction-form").elements.transaction_date.value=today();$("transaction-title").textContent="Add transaction";$("save").textContent="Save transaction";}
$("cancel-edit").onclick=resetEditor;
$("clear-filters").onclick=async()=>{try{$("filter-form").reset();await load();}catch(e){flash(e.message);}};
bindForm("filter-form",async()=>{await load();});
bindForm("transaction-form",async f=>{await api("transactions",f);resetEditor();await load();flash("Transaction saved.",true);});
async function start(){const user=await api("me");$("auth").hidden=true;$("head-actions").hidden=false;$("dashboard").hidden=false;$("user-label").textContent=user.name;$("welcome").textContent="Welcome, "+user.name;resetEditor();await load();}
function edit(t){for(const [key,value] of Object.entries(t)){const field=$("transaction-form").elements.namedItem(key);if(field)field.value=value??"";}$("transaction-title").textContent="Edit transaction";$("save").textContent="Save changes";$("transaction-form").scrollIntoView({behavior:"smooth",block:"center"});}
async function remove(t){if(!confirm("Delete this transaction?"))return;try{await api("delete",{id:t.id});if($("transaction-form").elements.id.value===String(t.id))resetEditor();await load();flash("Transaction deleted.",true);}catch(e){flash(e.message);}}
function renderTable(items){
 const target=$("transactions");target.replaceChildren();$("record-count").textContent=items.length+" records";
 if(!items.length){target.append(node("p","No transactions found. Add a transaction or adjust your filters.","empty"));return;}
 const table=node("table"),head=node("thead"),tr=node("tr");["Date","Category","Type","Amount","Note","Actions"].forEach(v=>tr.append(node("th",v)));head.append(tr);table.append(head);
 const tbody=node("tbody");
 for(const t of items){const row=node("tr"),amount=node("span",(t.type==="INCOME"?"+":"−")+fmt.format(t.amount),t.type==="INCOME"?"income":"expense"),actions=node("div",undefined,"form-actions");
 actions.append(button("Edit",()=>edit(t)),button("Delete",()=>remove(t),"danger small"));
 [t.transaction_date,t.category,t.type,amount,t.note||"—",actions].forEach((v,i)=>{const cell=node("td");if(i===4)cell.className="note-cell";if(v instanceof HTMLElement)cell.append(v);else cell.textContent=v;row.append(cell);});tbody.append(row);}
 table.append(tbody);target.append(table);
}
async function load(){
 const selected=$("filter-form").elements.category.value;
 const d=await api("dashboard?"+new URLSearchParams(new FormData($("filter-form"))));
 $("balance").textContent=fmt.format(d.balance);$("balance").classList.toggle("negative",d.balance<0);$("income").textContent=fmt.format(d.income);$("expense").textContent=fmt.format(d.expense);
 const category=$("filter-form").elements.category;category.replaceChildren();const all=node("option","All categories");all.value="";category.append(all);
 for(const c of d.allCategories){const opt=node("option",c.category);opt.value=c.category;category.append(opt);}if([...category.options].some(o=>o.value===selected))category.value=selected;
 $("chart").replaceChildren();if(!d.categories.length)$("chart").append(node("p","No expense categories for this selection.","empty"));
 for(const c of d.categories){const row=node("div",undefined,"chart-row"),progress=node("progress");progress.max=Math.max(Number(d.expense),.01);progress.value=Number(c.amount);progress.setAttribute("aria-label",c.category+" amount "+fmt.format(c.amount));
 row.append(node("span",c.category),node("strong",fmt.format(c.amount)),progress);$("chart").append(row);}
 renderTable(d.transactions);
}
start().catch(()=>{});
