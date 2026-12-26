/** Whether this is a whole number of days, 1 to 30, before contacts are told about missed check-ins. */
export const isAlertDays = (value) => {
  const days = Number(value);
  return String(value).trim() !== '' && Number.isInteger(days) && days >= 1 && days <= 30;
};
