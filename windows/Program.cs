
using System;
using System.IO;
using System.IO.Ports;
using System.Net.Sockets;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Threading;

class Program
{
    const uint INPUT_MOUSE = 0;
    const uint MOUSEEVENTF_MOVE = 0x0001;
    const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    const uint MOUSEEVENTF_LEFTUP = 0x0004;
    const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    const uint MOUSEEVENTF_WHEEL = 0x0800;

    [StructLayout(LayoutKind.Sequential)]
    struct INPUT
    {
        public uint type;
        public InputUnion U;
    }

    [StructLayout(LayoutKind.Explicit)]
    struct InputUnion
    {
        [FieldOffset(0)]
        public MOUSEINPUT mi;
    }

    [StructLayout(LayoutKind.Sequential)]
    struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public uint mouseData;
        public uint dwFlags;
        public uint time;
        public UIntPtr dwExtraInfo;
    }

    [DllImport("user32.dll", SetLastError = true)]
    static extern uint SendInput(
        uint nInputs,
        INPUT[] pInputs,
        int cbSize
    );

    static void Mouse(uint flags, int dx, int dy, uint data)
    {
        INPUT input = new INPUT();
        input.type = INPUT_MOUSE;

        input.U.mi.dx = dx;
        input.U.mi.dy = dy;
        input.U.mi.mouseData = data;
        input.U.mi.dwFlags = flags;
        input.U.mi.time = 0;
        input.U.mi.dwExtraInfo = UIntPtr.Zero;

        INPUT[] inputs = new INPUT[] { input };

        SendInput(
            1,
            inputs,
            Marshal.SizeOf(typeof(INPUT))
        );
    }

    static void HandleCommand(string line)
    {
        if (String.IsNullOrEmpty(line))
            return;

        string[] parts = line.Split('|');

        try
        {
            if (parts[0] == "M" && parts.Length >= 3)
            {
                int x = Int32.Parse(parts[1]);
                int y = Int32.Parse(parts[2]);

                Mouse(MOUSEEVENTF_MOVE, x, y, 0);
            }
            else if (parts[0] == "W" && parts.Length >= 2)
            {
                int value = Int32.Parse(parts[1]);

                Mouse(
                    MOUSEEVENTF_WHEEL,
                    0,
                    0,
                    unchecked((uint)value)
                );
            }
            else if (parts[0] == "DOWN")
            {
                Mouse(MOUSEEVENTF_LEFTDOWN, 0, 0, 0);
            }
            else if (parts[0] == "UP")
            {
                Mouse(MOUSEEVENTF_LEFTUP, 0, 0, 0);
            }
            else if (parts[0] == "CLICK")
            {
                Mouse(MOUSEEVENTF_LEFTDOWN, 0, 0, 0);
                Mouse(MOUSEEVENTF_LEFTUP, 0, 0, 0);
            }
            else if (parts[0] == "RIGHT")
            {
                Mouse(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0);
                Mouse(MOUSEEVENTF_RIGHTUP, 0, 0, 0);
            }
        }
        catch (Exception)
        {
        }
    }

    static void RunUsb()
    {
        ProcessStartInfo info = new ProcessStartInfo();
        info.FileName = "adb";
        info.Arguments =
            "forward tcp:26761 localabstract:touchbridge";
        info.CreateNoWindow = true;
        info.UseShellExecute = false;

        Process process = Process.Start(info);
        process.WaitForExit();

        if (process.ExitCode != 0)
            throw new Exception("Не удалось выполнить adb forward");

        TcpClient client = new TcpClient();

        Console.WriteLine("Ожидание планшета...");

        int attempts = 0;

        while (attempts < 30)
        {
            try
            {
                client.Connect("127.0.0.1", 26761);
                break;
            }
            catch (Exception)
            {
                attempts++;
                Thread.Sleep(1000);
            }
        }

        if (!client.Connected)
            throw new Exception("Планшет не подключился");

        Console.WriteLine("TouchBridge подключён по USB.");

        using (client)
        using (StreamReader reader =
            new StreamReader(client.GetStream()))
        {
            string line;

            while ((line = reader.ReadLine()) != null)
            {
                HandleCommand(line);
            }
        }
    }

    static void RunBluetooth(string portName)
    {
        using (SerialPort port = new SerialPort(
            portName, 115200, Parity.None, 8, StopBits.One))
        {
            port.NewLine = "\n";
            port.ReadTimeout = -1;
            port.Open();

            Console.WriteLine(
                "TouchBridge подключён через " + portName
            );

            while (true)
            {
                string line = port.ReadLine();
                HandleCommand(line);
            }
        }
    }

    static int Main(string[] args)
    {
        try
        {
            if (args.Length == 1 &&
                args[0].ToLower() == "usb")
            {
                RunUsb();
            }
            else if (args.Length == 2 &&
                args[0].ToLower() == "com")
            {
                RunBluetooth(args[1]);
            }
            else
            {
                Console.WriteLine("TouchBridge Receiver");
                Console.WriteLine("");
                Console.WriteLine("USB:       TouchBridgeReceiver.exe usb");
                Console.WriteLine("Bluetooth: TouchBridgeReceiver.exe com COM7");
            }
        }
        catch (Exception e)
        {
            Console.WriteLine("Ошибка: " + e.Message);
            return 1;
        }

        return 0;
    }
}
