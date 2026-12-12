#!/bin/sh

dir=`dirname $0`

# Forward -D options to the JVM as real system properties, in addition to
# passing them to ant as project properties. Ant's -D only sets project
# properties: System.getProperty in this (the builder) JVM is what bake-time
# readers consult (proven 2026-10-09: ant -D gives project.prop=[false] but
# system.prop=[null], so -Djnode.l2.inline=false silently did nothing).
# The ant side must keep receiving them too: it feeds the generated
# org.jnode.vm.compiler.CompilerFlags template tokens (the compile-path
# flags now read those constants, not properties) and task attributes like
# jnode.compiler / my-conf.dir (bootimage task).
javaprops=""
for arg in "$@"; do
    case "$arg" in
        -D*) javaprops="$javaprops $arg" ;;
    esac
done

# Boot-image generation emits native code into buffers that grow by copying, so
# the builder's peak is several times a single method's code size. At the old
# 768M ceiling X86BinaryAssembler.ensureSize OOMs on the 64-bit image (Java CI
# run 46766952068: "[bootimage] java.lang.OutOfMemoryError: Java heap space" at
# all/build-x86.xml:281). 2G leaves headroom on a 4GB runner; JNODE_MAXHEAP
# overrides it for machines with less room.
java -Xmx${JNODE_MAXHEAP:-2G} -Xms256M $javaprops -jar $dir/core/lib/ant-launcher.jar -lib $JAVA_HOME/lib -lib $dir/core/lib -f $dir/all/build.xml "$@"
