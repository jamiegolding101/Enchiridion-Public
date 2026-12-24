// A local rehearsal. These commands can never create a real subscription.
// Keep billing on the practice, separate from individual patient approvals.
export const monthlyPrice = Object.freeze({currency:'aud', amount:1500, interval:'month'});

function nextMonth(start) {
  const date = new Date(start);
  const day = date.getUTCDate();
  date.setUTCMonth(date.getUTCMonth() + 1, 1);
  const lastDay = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth()+1, 0)).getUTCDate();
  date.setUTCDate(Math.min(day, lastDay));
  return date.getTime();
}

export function planView(plan, now) {
  const dashboard = plan.until > now && ['active','ending'].includes(plan.state);
  const expired = !dashboard && ['active','ending'].includes(plan.state);
  return {...monthlyPrice, ...plan, state:expired ? 'expired' : plan.state, dashboard};
}

export function simulatePlan(plan, command, now) {
  const view = planView(plan, now);
  if (command.version !== plan.version) return false;
  switch (command.choice) {
    case 'subscribe':
      if (view.dashboard) return false;
      plan.state = 'active';
      plan.until = nextMonth(now);
      break;
    case 'cancel':
      if (view.state !== 'active') return false;
      plan.state = 'ending';
      break;
    case 'refund':
    case 'fail':
      if (!view.dashboard || (command.choice === 'fail' && view.state === 'ending')) return false;
      plan.state = command.choice === 'refund' ? 'refunded' : 'failed';
      plan.until = now;
      break;
    default: return false;
  }
  plan.version++;
  return true;
}
