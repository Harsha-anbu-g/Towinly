import api from './axios';

/** Return the signed-in person's profile. */
export async function getMyProfile() {
  return (await api.get('/profile/me'))?.data;
}

/** Save the helper's profile fields and return the result. */
export async function saveHelperProfile(profile) {
  return (await api.put('/profile/helper', profile))?.data;
}

/** Save the elder's profile fields and return the result. */
export async function saveElderProfile(profile) {
  return (await api.put('/profile/elder', profile))?.data;
}

/** Upload a photo and return its URL. */
export async function uploadProfilePhoto(form) {
  return (await api.put('/profile/photo', form, { headers: { 'Content-Type': 'multipart/form-data' } }))?.data;
}

/** Save a phone number and return confirmation. */
export async function savePhoneNumber(contact) {
  return (await api.put('/profile/phone', contact))?.data;
}

/** Save coordinates and an optional city and return confirmation. */
export async function saveProfileLocation({ lat, lng, city }) {
  const location = { locationLat: lat, locationLng: lng };
  if (city != null) location.city = city;
  return (await api.put('/profile/location', location))?.data;
}

/** Hide or show the signed-in person's town on what other people see. */
export async function setTownHidden(hidden) {
  await api.put('/profile/town-visibility', { hidden });
}

/** Return coordinates and city for a location search. */
export async function findLocation(query) {
  return (await api.get(`/geocode/search?q=${encodeURIComponent(query)}`))?.data;
}

/** Return the reviews the signed-in person has written, each with the request it was about. */
export async function listReviewsIGave() {
  return (await api.get('/reviews/given'))?.data ?? [];
}

/** Return the signed-in person's reviews. */
export async function listMyReviews() {
  return (await api.get('/reviews/mine'))?.data;
}

/** Return public reviews for a user ID. */
export async function listUserReviews(id) {
  return (await api.get(`/reviews/user/${id}`))?.data;
}

/** Return the signed-in person's trust score breakdown. */
export async function getTrustScore() {
  return (await api.get('/trust/my-score'))?.data;
}
