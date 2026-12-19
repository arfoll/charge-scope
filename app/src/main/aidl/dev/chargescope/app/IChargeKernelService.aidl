// AIDL interface for the optional Shizuku UserService. The service runs in a separate process
// with the identity of the Shizuku backend (shell UID 2000 via ADB, or root UID 0 via Sui/root).
package dev.chargescope.app;

interface IChargeKernelService {
    // Reserved destroy transaction code used by Shizuku's UserService implementation.
    void destroy() = 16777114;

    // Returns a KernelDumpCodec (CSK1) text snapshot of readable power_supply, UDC and Type-C nodes.
    String readKernelDump() = 2;
}
