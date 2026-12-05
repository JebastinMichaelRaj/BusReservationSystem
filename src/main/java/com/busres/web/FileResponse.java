package com.busres.web;

/** A non-JSON response such as a ticket download. */
record FileResponse(String contentType, String fileName, byte[] body) {
}
