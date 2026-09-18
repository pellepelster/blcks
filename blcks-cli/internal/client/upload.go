package client

import (
	"bytes"
	"context"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"os"
	"path/filepath"
	"strings"
)

// Uploader posts a file to the API as a multipart form, streaming it from the disk.
//
// The generated client cannot. It reads the whole file into memory and then copies it into a
// buffer holding the whole request body, so an archive the size the backend allows needs
// twice that in memory, and nothing reaches the network until all of it is built. Streaming
// keeps the memory constant however large the file is, and it is what makes a progress bar
// mean anything: a byte read here is a byte going out.
//
// This is the one endpoint the CLI addresses by hand. It is here, beside the bearer token,
// because what it adds is transport rather than anything the spec says - and the path below
// is the only piece of the spec it repeats.
type Uploader struct {
	client *http.Client
	apiURL string
}

// NewUploader builds an uploader for the same installation, and with the same bearer token,
// as [New].
func NewUploader(apiURL string, token TokenSource) *Uploader {
	return &Uploader{
		client: &http.Client{Transport: &bearerTransport{base: http.DefaultTransport, token: token}},
		apiURL: strings.TrimSuffix(apiURL, "/"),
	}
}

// Upload posts [file] to [path] as the form field [field], and answers the response body.
//
// [size] is what the file holds, which has to be known up front: it is what makes the request
// one of a declared length rather than a chunked one, and what a caller draws a bar against.
// Everything read out of [body] is read once and streamed, so [body] is normally the file
// wrapped in whatever is counting.
func (u *Uploader) Upload(
	ctx context.Context,
	path string,
	field string,
	file *os.File,
	size int64,
	body io.Reader,
) ([]byte, *http.Response, error) {
	// The part header is built by the multipart writer rather than by hand, so the framing is
	// what every other multipart body in the world has. Only the header is written into the
	// buffer; the bytes themselves are streamed after it.
	var header bytes.Buffer
	writer := multipart.NewWriter(&header)
	if _, err := writer.CreateFormFile(field, filepath.Base(file.Name())); err != nil {
		return nil, nil, err
	}
	trailer := "\r\n--" + writer.Boundary() + "--\r\n"

	request, err := http.NewRequestWithContext(ctx, http.MethodPost, u.apiURL+path,
		io.MultiReader(bytes.NewReader(header.Bytes()), body, strings.NewReader(trailer)))
	if err != nil {
		return nil, nil, err
	}

	// Set by hand because the body is a reader of no length the http package knows. Without
	// it the request is sent chunked, which a server may refuse and a proxy may buffer whole -
	// which would undo the streaming.
	request.ContentLength = int64(header.Len()) + size + int64(len(trailer))
	request.Header.Set("Content-Type", writer.FormDataContentType())
	request.Header.Set("Accept", "application/json")

	// No GetBody, deliberately: the file is read once, so a redirect cannot be followed by
	// resending it. The API does not redirect, and failing is better than a second upload
	// nobody asked for.
	response, err := u.client.Do(request)
	if err != nil {
		// Through [TransportError] for the reason [Error] is: a signed-out upload fails in
		// the bearer transport, and net/http would otherwise bury that behind the url.
		return nil, nil, TransportError(err)
	}
	defer response.Body.Close()

	answer, err := io.ReadAll(response.Body)
	if err != nil {
		return nil, response, err
	}

	if response.StatusCode >= http.StatusMultipleChoices {
		return answer, response, uploadError(response, answer)
	}
	return answer, response, nil
}

// uploadError says what the backend said. Its message is the reason an upload is refused -
// the file is empty, or larger than the type allows - so the status alone would hide it.
func uploadError(response *http.Response, body []byte) error {
	if response.StatusCode == http.StatusUnauthorized {
		// an AuthError, as every other call answers, so the CLI exits with ExitSignedOut (3)
		return &AuthError{Message: "not logged in, run `blcks-cli auth login`"}
	}

	if detail := strings.TrimSpace(string(body)); detail != "" {
		return fmt.Errorf("%s: %s", response.Status, detail)
	}
	return fmt.Errorf("%s", response.Status)
}
