package client

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"

	"github.com/pellepelster/blcks/blcks-cli/internal/ports"
)

// The connect endpoint is not in the OpenAPI spec yet - the controller side of it is
// still to be built - so it is called by hand here rather than through the generated
// client in internal/api. Once ConnectController exists, `mise run dev:generate` picks it
// up and this file goes away in favour of the generated ConnectControllerAPI. The shapes
// below are the contract that endpoint is being built to.

const (
	// StatusReady means the peer is installed on the server and the tunnel can be opened.
	StatusReady = "ready"
	// StatusPending means the peer is being installed - an ansible run on the server -
	// and the caller should ask again.
	StatusPending = "pending"
)

// ConnectRequest asks for access to one service in one environment.
//
// Only the public half of the device key is sent. There is no separate enrolment step:
// an unknown key is enrolled by this call, and a known one is recognised, so connecting
// twice from one machine costs nothing.
type ConnectRequest struct {
	Environment string `json:"environment,omitempty"`
	PublicKey   string `json:"publicKey"`
	DeviceName  string `json:"deviceName"`
}

type ConnectEndpoint struct {
	Host string `json:"host"`
	Port int    `json:"port"`
}

func (e ConnectEndpoint) Address() string {
	return fmt.Sprintf("%s:%d", e.Host, e.Port)
}

// ConnectResponse is everything needed to open the tunnel, plus what the service's
// manager says it exports.
type ConnectResponse struct {
	Status      string `json:"status"`
	Server      string `json:"server"`
	ServiceType string `json:"serviceType"`
	Environment string `json:"environment"`

	Endpoint        ConnectEndpoint `json:"endpoint"`
	ServerPublicKey string          `json:"serverPublicKey"`
	// ClientAddress is this device's address inside the tunnel.
	ClientAddress string `json:"clientAddress"`
	// PeerAddress is the server's address inside the tunnel.
	PeerAddress string `json:"peerAddress"`

	Ports []ports.Port `json:"ports"`
}

func (r ConnectResponse) Ready() bool { return r.Status == StatusReady }

type Connect struct {
	baseURL string
	http    *http.Client
}

func NewConnect(baseURL string, token TokenSource) *Connect {
	return &Connect{
		baseURL: strings.TrimSuffix(baseURL, "/"),
		http:    &http.Client{Transport: &bearerTransport{base: http.DefaultTransport, token: token}},
	}
}

func (c *Connect) Request(ctx context.Context, serviceID string, body ConnectRequest) (ConnectResponse, error) {
	encoded, err := json.Marshal(body)
	if err != nil {
		return ConnectResponse{}, err
	}

	endpoint := fmt.Sprintf("%s/api/v1/services/%s/connect", c.baseURL, serviceID)
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, bytes.NewReader(encoded))
	if err != nil {
		return ConnectResponse{}, err
	}
	request.Header.Set("Content-Type", "application/json")
	request.Header.Set("Accept", "application/json")

	response, err := c.http.Do(request)
	if err != nil {
		return ConnectResponse{}, fmt.Errorf("calling %s: %w", endpoint, err)
	}
	defer response.Body.Close()

	payload, err := io.ReadAll(response.Body)
	if err != nil {
		return ConnectResponse{}, fmt.Errorf("reading the answer from %s: %w", endpoint, err)
	}

	if response.StatusCode == http.StatusUnauthorized {
		return ConnectResponse{}, fmt.Errorf("not signed in, run `blcks login`")
	}
	if response.StatusCode >= http.StatusBadRequest {
		return ConnectResponse{}, fmt.Errorf("%s: %s", response.Status, strings.TrimSpace(string(payload)))
	}

	var connectResponse ConnectResponse
	if err := json.Unmarshal(payload, &connectResponse); err != nil {
		return ConnectResponse{}, fmt.Errorf("decoding the answer from %s: %w", endpoint, err)
	}
	return connectResponse, nil
}
