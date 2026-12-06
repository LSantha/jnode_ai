#!/bin/sh

dir=`dirname $0`
# Boot-image generation emits native code into buffers that grow by copying, so
# the builder's peak is several times a single method's code size. At the old
# 768M ceiling X86BinaryAssembler.ensureSize OOMs on the 64-bit image (Java CI
# run 46766952068: "[bootimage] java.lang.OutOfMemoryError: Java heap space" at
# all/build-x86.xml:281). 2G leaves headroom on a 4GB runner; JNODE_MAXHEAP
# overrides it for machines with less room.
java -Xmx${JNODE_MAXHEAP:-2G} -Xms256M -jar $dir/core/lib/ant-launcher.jar -lib $JAVA_HOME/lib -lib $dir/core/lib -f $dir/all/build.xml $*
