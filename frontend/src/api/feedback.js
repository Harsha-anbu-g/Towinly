import api from './axios';

/** Send feedback and return confirmation. */
export async function submitFeedback(feedback) {
  return (await api.post('/feedback', feedback))?.data;
}
