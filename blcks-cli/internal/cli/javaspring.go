package cli

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strconv"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
	"github.com/pellepelster/blcks/blcks-cli/internal/progress"
)

// javaSpringType is the service type these commands act on. A service of another type is refused
// rather than uploaded to: the artifact endpoint is generic, and only the type that declares an
// artifact takes one.
const javaSpringType = "java-spring"

// javaSpringJarArtifact is the artifact a java-spring service declares: the jar or the
// distribution it runs. It is the `artifactName` of ArtifactType.JavaSpringJar in the backend.
const javaSpringJarArtifact = "application-jar"

// artifactFields is how `java-spring upload-artifact` prints the stored generation in text format.
func artifactFields(item *api.ArtifactResponse) []output.Field {
	return []output.Field{
		{Label: "artifact", Value: item.Name},
		{Label: "resource id", Value: item.ResourceId},
		{Label: "id", Value: item.Id},
		{Label: "generation", Value: strconv.FormatInt(int64(item.Generation), 10)},
		{Label: "filename", Value: item.Filename},
		{Label: "content type", Value: output.TextOr(item.ContentType)},
		{Label: "size", Value: strconv.FormatInt(item.SizeBytes, 10)},
		{Label: "sha256", Value: item.Sha256},
		{Label: "created", Value: output.Time(item.Created)},
		{Label: "referenced", Value: output.Bool(item.Referenced)},
	}
}

func newJavaSpringCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "java-spring",
		Short: "Act on the java-spring services of this account",
		Long: "Acts on services of type java-spring: the ones that run a jar or a\n" +
			"distribution the account uploads. `services list --type java-spring` says\n" +
			"which those are.",
		Example: "  blcks-cli java-spring upload-artifact build/libs/app.jar --name app",
	}
	command.AddCommand(newJavaSpringUploadArtifactCommand(opts))
	return command
}

// uploadOptions is what `upload-artifact` was told beside which service it uploads to.
type uploadOptions struct {
	// noProgress turns the bar off on a terminal that has one. A bar is drawn only on a
	// terminal anyway, so this is for a person who wants their terminal quiet.
	noProgress bool
}

func newJavaSpringUploadArtifactCommand(opts *options) *cobra.Command {
	want := &selector{}
	uploadOpts := &uploadOptions{}

	command := &cobra.Command{
		Use:   "upload-artifact <file>",
		Short: "Upload the archive a java-spring service runs, and select it",
		Long: "Uploads a jar or a distribution to the java-spring service that --name or\n" +
			"--resource-id names, and selects it as the archive the service runs.\n\n" +
			"The upload keeps the generation that was selected before, so an earlier one can\n" +
			"be selected again in the console. A deployment already rolled out keeps the\n" +
			"archive it was made with, because a rollout pins what it runs: `services deploy`\n" +
			"is what puts the new one on a machine.\n\n" +
			"Answers the stored artifact: its generation, size and sha256. Notes on what\n" +
			"happened and the progress bar go to stderr; the bar is drawn only on a\n" +
			"terminal, and --no-progress turns it off there too. Exit code 1 when the\n" +
			"service is not of type java-spring or the file cannot be read, 4 when the\n" +
			"account has no service by that name.",
		Example: "  blcks-cli java-spring upload-artifact build/libs/app.jar --name app\n" +
			"  blcks-cli java-spring upload-artifact app.jar --name app --format json | jq -r .generation\n" +
			"  blcks-cli java-spring upload-artifact app.jar --name app && blcks-cli services deploy --service-name app --environment default",
		Args: cobra.ExactArgs(1),
		RunE: func(cmd *cobra.Command, args []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			found, err := resolveService(ctx, session, *want)
			if err != nil {
				return err
			}
			if found.Type != javaSpringType {
				return fmt.Errorf("service %q is of type %s, and only a %s service takes an %s",
					found.Name, found.Type, javaSpringType, javaSpringJarArtifact)
			}

			file, err := os.Open(args[0])
			if err != nil {
				return err
			}
			defer file.Close()

			// A directory opens like a file and would be sent as an empty part, which the
			// backend then refuses for the wrong reason.
			info, err := file.Stat()
			if err != nil {
				return err
			}
			if info.IsDir() {
				return fmt.Errorf("%s is a directory, not an archive", args[0])
			}

			messages := cmd.ErrOrStderr()

			artifact, err := upload(ctx, session, found.Id, file, info.Size(), progressBar(messages, uploadOpts, info))
			if err != nil {
				return err
			}

			fmt.Fprintf(messages, "uploaded %s to service %s as generation %d\n",
				artifact.Filename, found.Name, artifact.Generation)

			// Storing the bytes and running them are two steps in the API, and a person who
			// uploaded an archive from a command line means to run it. Only the artifact is
			// posted: a null field leaves the stored one alone, so the ports and the rest of
			// the configuration are not touched.
			if _, httpResponse, err := session.api(ctx).JavaSpringControllerAPI.
				UpdateJavaSpringService(ctx, found.Id).
				UpdateJavaSpringRequest(api.UpdateJavaSpringRequest{Artifact: &artifact.Id}).
				Execute(); err != nil {
				return client.Error(err, httpResponse)
			}

			fmt.Fprintf(messages, "service %s now runs generation %d\n", found.Name, artifact.Generation)

			// What the command answers is the artifact; what it did is a note, so it goes to
			// stderr and a pipe reads the answer alone.
			return output.Entity(cmd.OutOrStdout(), session.format, artifact, artifactFields(artifact))
		},
	}

	addSelectorFlags(command, want, "service")
	command.Flags().BoolVar(&uploadOpts.noProgress, "no-progress", false, "Do not draw the progress bar")

	return command
}

// progressBar is the bar this upload draws, or nothing.
//
// Nothing when the person asked for nothing, and nothing when what a bar would be drawn on is
// not a terminal: a pipe or a build log would be left holding every frame of the animation,
// and the notes the command prints already say what happened.
func progressBar(messages io.Writer, uploadOpts *uploadOptions, info os.FileInfo) *progress.Bar {
	if uploadOpts.noProgress || !progress.IsTerminal(messages) {
		return nil
	}
	return progress.New(messages, info.Size(), filepath.Base(info.Name()))
}

// upload streams the archive to the service and answers the generation it was stored as.
//
// The bar ends before anything else is printed, whether the upload finished or failed, so a
// message never lands on the half-drawn line.
func upload(
	ctx context.Context,
	session *session,
	serviceID string,
	file *os.File,
	size int64,
	bar *progress.Bar,
) (*api.ArtifactResponse, error) {
	defer bar.Done()

	body, _, err := session.uploader(ctx).Upload(
		ctx,
		fmt.Sprintf("/api/v1/services/%s/artifacts/%s", serviceID, javaSpringJarArtifact),
		"file",
		file,
		size,
		bar.Wrap(file),
	)
	if err != nil {
		return nil, err
	}

	var artifact api.ArtifactResponse
	if err := json.Unmarshal(body, &artifact); err != nil {
		return nil, fmt.Errorf("the upload was stored but its answer could not be read: %w", err)
	}
	return &artifact, nil
}
