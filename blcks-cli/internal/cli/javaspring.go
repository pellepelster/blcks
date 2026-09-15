package cli

import (
	"fmt"
	"os"
	"strconv"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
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
		Short: "Act on the java-spring services of this tenant",
	}
	command.AddCommand(newJavaSpringUploadArtifactCommand(opts))
	return command
}

func newJavaSpringUploadArtifactCommand(opts *options) *cobra.Command {
	want := &selector{}

	command := &cobra.Command{
		Use:   "upload-artifact <file>",
		Short: "Upload the archive a java-spring service runs",
		Long: "Uploads a jar or a distribution to the java-spring service that --name or\n" +
			"--resource-id names, and prints the generation it was stored as.\n\n" +
			"The upload stores a new generation and changes nothing else. Which generation\n" +
			"the service runs stays what it was, so a deployment keeps the archive it was\n" +
			"rolled out with until the service is changed to the new one.",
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

			artifact, httpResponse, err := session.api(ctx).ArtifactsControllerAPI.
				UploadServiceArtifact(ctx, found.Id, javaSpringJarArtifact).
				File(file).
				Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			// What the command answers is the artifact; that it was stored is a note, so it
			// goes to stderr and a pipe reads the answer alone.
			fmt.Fprintf(cmd.ErrOrStderr(), "uploaded %s to service %s as generation %d\n",
				artifact.Filename, found.Name, artifact.Generation)

			return output.Entity(cmd.OutOrStdout(), session.format, artifact, artifactFields(artifact))
		},
	}

	addSelectorFlags(command, want, "service")
	return command
}
