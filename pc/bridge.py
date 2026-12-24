"""One USB owner for the desktop acceptance window."""
import sys
import base64
from usb.core import USBTimeoutError

from scope_usb import Scope


def serve():
    scope = Scope()
    for request in sys.stdin:
        command = request.strip()
        if command == ":DECode? M":
            data = scope.query(command)
            while b"# end" not in data and len(data) < 4096:
                data += scope.recv(timeout=750)
            if b"# end" not in data:
                raise ValueError("Incomplete USB reply")
            reply = data.splitlines()[0].decode("ascii")
        elif command.startswith(":DATa:WAVe:SCReen:"):
            reply = base64.b64encode(scope.framed(command)).decode("ascii")
        elif command.startswith(":MEASurement:") and command.endswith("?"):
            try:
                reply = scope.query(command).decode("ascii").strip()
            except USBTimeoutError:
                # Keep the USB owner alive if optional measurement queries are unavailable.
                reply = ""
        elif command.endswith("?"):
            reply = scope.query(command).decode("ascii").strip()
        elif command == ":AUToseton 1" or command.startswith((":DMM:", ":MODe ", ":CH1:", ":CH2:", ":HORizontal:",
                                 ":TRIGger:", ":RUNNing ", ":FUNCtion", ":CHANnel ")):
            scope.send(command)
            reply = "sent"
        else:
            raise ValueError(command)
        print(reply, flush=True)


if __name__ == "__main__":
    serve()
