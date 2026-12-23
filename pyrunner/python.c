// The python command. As the first process in the terminal it runs Python in a
// child, so that it can wait for the screen to receive the last output: the
// terminal stops reading as soon as the process it started has ended.
#include <Python.h>

#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

// Ask the terminal for its status. The answer comes after all earlier output.
static void wait_for_screen(void)
{
    struct termios mode;
    if (tcgetattr(STDIN_FILENO, &mode) != 0)
        return;
    cfmakeraw(&mode);
    tcsetattr(STDIN_FILENO, TCSAFLUSH, &mode);
    if (write(STDOUT_FILENO, "\033[5n", 4) != 4)
        return;
    struct pollfd input = {.fd = STDIN_FILENO, .events = POLLIN};
    char c = 0;
    while (c != 'n' && poll(&input, 1, 3000) > 0 && read(STDIN_FILENO, &c, 1) == 1)
        ;
}

int main(int argc, char **argv)
{
    if (getsid(0) != getpid() || !isatty(STDIN_FILENO) || !isatty(STDOUT_FILENO))
        return Py_BytesMain(argc, argv);

    // Android apps ignore SIGHUP and programs inherit that. Restore it, so that
    // programs started by the script end with the terminal when it is stopped.
    signal(SIGHUP, SIG_DFL);

    pid_t child = fork();
    if (child == 0) {
        prctl(PR_SET_PDEATHSIG, SIGKILL);
        return Py_BytesMain(argc, argv);
    }
    if (child < 0) {
        perror("fork");
        return 1;
    }
    // Ctrl+C reaches both processes and is meant for Python.
    signal(SIGINT, SIG_IGN);
    signal(SIGQUIT, SIG_IGN);
    int status;
    while (waitpid(child, &status, 0) < 0)
        if (errno != EINTR)
            return 1;
    wait_for_screen();
    return WIFSIGNALED(status) ? 128 + WTERMSIG(status) : WEXITSTATUS(status);
}
