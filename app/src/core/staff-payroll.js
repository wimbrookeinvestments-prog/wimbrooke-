import { apiRequest } from "./api.js";
import { getRecord, putRecord } from "./local-db.js";

const userKey=session=>String(session.user.id);
const staffCacheKey=session=>`staff-directory:${userKey(session)}`;

function staffProjection(rows) {
  return (Array.isArray(rows)?rows:[]).slice(0,1000).map(row=>({
    id:String(row.id||""),username:String(row.username||""),
    fullName:String(row.full_name||row.fullName||""),
    role:String(row.role||""),branch:String(row.branch||""),
    active:row.active===true||row.active===1
  }));
}

export async function loadStaffDirectory(session) {
  if(session.user.role!=="admin") throw new Error("Administrator access is required for staff management.");
  const key=staffCacheKey(session);
  if(navigator.onLine) {
    try {
      const response=await apiRequest("/api/admin/staff",{token:session.token});
      const staff=staffProjection(response.staff||response.users);
      const savedAt=new Date().toISOString();
      await putRecord("meta",{key,userId:userKey(session),staff,savedAt});
      return {staff,source:"server",savedAt};
    } catch(error) { if(error.code!=="NETWORK_ERROR") throw error; }
  }
  const saved=await getRecord("meta",key);
  if(!saved||saved.userId!==userKey(session)) throw new Error("No saved staff directory. Load it while online first.");
  return {staff:staffProjection(saved.staff),source:"device",savedAt:saved.savedAt};
}

export async function loadStaffActivity(session) {
  if(session.user.role!=="admin") throw new Error("Administrator access is required for staff activity.");
  if(!navigator.onLine) throw new Error("Staff activity is not cached offline because audit details may contain sensitive information. Reconnect to view the latest activity.");
  const response=await apiRequest("/api/admin/activity",{token:session.token});
  return response.activities||response.activity||response.logs||[];
}

// Pure calculation only. This deliberately does not persist salary, deductions,
// employee contact details, or payslip data in browser storage.
export function calculatePayroll(input) {
  const basic=Number(input.basicSalary||0);
  const overtime=Number((Number(input.ot15Hours||0)*6.5+Number(input.ot20Hours||0)*9).toFixed(2));
  const gross=Number((basic+overtime).toFixed(2)),bonus=Number(input.bonus||0),cashIn=Number(input.cashIn||0);
  const total=gross+bonus+cashIn;
  const paye=Number(input.paye||0),nssa=Number(input.nssa||0);
  const medical=Number(input.medicalAid||0),funeral=Number(input.funeralPolicy||0);
  const deductions=Number((paye+nssa+medical+funeral).toFixed(2));
  const values=[basic,overtime,gross,bonus,cashIn,total,paye,nssa,medical,funeral,deductions];
  if(values.some(x=>!Number.isFinite(x)||x<0)) throw new Error("Payroll amounts must be valid non-negative numbers.");
  return {basic,overtime,gross,bonus,cashIn,total,paye,nssa,medical,funeral,deductions,net:total-deductions};
}
